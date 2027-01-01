// SPDX-License-Identifier: GPL-3.0-or-later
//
// Derived from tiann/iDroid app/jni/keygrab.c (GPL-3.0-or-later).
// This worker runs inside a Shizuku shell UserService. A grab expires unless the
// foreground client returns a fresh challenge through both control and event pipes.

#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <jni.h>
#include <linux/input.h>
#include <poll.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/inotify.h>
#include <time.h>
#include <unistd.h>

#ifndef INPUT_DEVICE_DIR
#define INPUT_DEVICE_DIR "/dev/input"
#endif
#define MAX_DEVICES 32
#define LEASE_MS 1500
#define CHALLENGE_MS 250
#define BITS(n) (((n) + 7) / 8)
#define TEST(bits, n) (((bits)[(n) / 8] >> ((n) % 8)) & 1)

#define DEV_KBD   1
#define DEV_MOUSE 2
#define DEV_BOTH  3

struct device {
  int fd;
  char node[32];
  int type;     // bitmask of DEV_KBD / DEV_MOUSE
  int grabbed;
  int dropped;  // events lost: skip to next SYN_REPORT, then resync with EVIOCGKEY
  long tag;     // session id it is or was last held for
  long long since, until;  // held interval in CLOCK_MONOTONIC microseconds (until==0: still held)
  int rel_x, rel_y;
  int rel_wheel, rel_hwheel;
  unsigned char down[BITS(KEY_CNT)];  // keys/buttons reported down in this session
};

static struct device devices[MAX_DEVICES];
static long session;
static int grab_mask;
static int reported_kbd = -1;
static int reported_mouse = -1;
static int event_fd;
static int failed;
static long challenge;
static long pending_challenge;
static long long deadline;
static long long next_challenge;

static void emit(const char *format, ...) {
  if (failed) return;
  char frame[64];
  va_list args;
  va_start(args, format);
  int len = vsnprintf(frame, sizeof frame, format, args);
  va_end(args);
  if (len <= 0 || len >= (int)sizeof frame ||
      write(event_fd, frame, (size_t)len) != len) {
    failed = 1;
  }
}

static int is_mouse_button(int code) {
  switch (code) {
    case BTN_LEFT:
    case BTN_RIGHT:
    case BTN_MIDDLE:
    case BTN_SIDE:
    case BTN_EXTRA:
    case BTN_FORWARD:
    case BTN_BACK:
      return 1;
    default:
      return 0;
  }
}

static int classify_device(int fd) {
  struct input_id id;
  if (ioctl(fd, EVIOCGID, &id) < 0) return 0;

  unsigned char ev[BITS(EV_CNT)] = {0};
  if (ioctl(fd, EVIOCGBIT(0, sizeof ev), ev) < 0) return 0;

  // Never touch touchscreens, styluses, or absolute touchpads.
  if (TEST(ev, EV_ABS)) return 0;
  if (!TEST(ev, EV_KEY)) return 0;

  unsigned char keys[BITS(KEY_CNT)] = {0};
  if (ioctl(fd, EVIOCGBIT(EV_KEY, sizeof keys), keys) < 0) return 0;

  int type = 0;

  // Keyboard: allow BUS_VIRTUAL only for the known detachable keyboard ID (same whitelist as iDroid).
  int kbd_bus_ok = (id.bustype != BUS_VIRTUAL) || (id.vendor == 0x15d9 && id.product == 0x00a3);
  if (kbd_bus_ok &&
      TEST(keys, KEY_A) && TEST(keys, KEY_Z) && TEST(keys, KEY_SPACE) && TEST(keys, KEY_ENTER)) {
    type |= DEV_KBD;
  }

  // Mouse: require relative X/Y axes and BTN_LEFT, exclude virtual devices.
  if (id.bustype != BUS_VIRTUAL && TEST(ev, EV_REL)) {
    unsigned char rel[BITS(REL_CNT)] = {0};
    if (ioctl(fd, EVIOCGBIT(EV_REL, sizeof rel), rel) < 0) return 0;
    if (TEST(rel, REL_X) || TEST(rel, REL_Y)) {
      if (!TEST(rel, REL_X) || !TEST(rel, REL_Y) || !TEST(keys, BTN_LEFT)) return 0;
      if (!(type & DEV_KBD) && (TEST(keys, KEY_A) || TEST(keys, KEY_Z) ||
                               TEST(keys, KEY_SPACE) || TEST(keys, KEY_ENTER))) return 0;
      type |= DEV_MOUSE;
    }
  }

  return type;
}

static int any_down(int fd) {
  unsigned char state[BITS(KEY_CNT)] = {0};
  if (ioctl(fd, EVIOCGKEY(sizeof state), state) < 0) return 1;  // cannot tell: refuse grab
  for (size_t i = 0; i < sizeof state; ++i)
    if (state[i]) return 1;
  return 0;
}

static long long now_us(void) {
  struct timespec t;
  clock_gettime(CLOCK_MONOTONIC, &t);
  return t.tv_sec * 1000000LL + t.tv_nsec / 1000;
}

static int owned(const struct device *d, const struct input_event *e) {
  long long t = e->input_event_sec * 1000000LL + e->input_event_usec;
  return d->since && t >= d->since && (!d->until || t < d->until);
}

static void flush_motion(struct device *d) {
  if (d->rel_x != 0 || d->rel_y != 0) {
    emit("m %ld %d %d\n", d->tag, d->rel_x, d->rel_y);
    d->rel_x = 0;
    d->rel_y = 0;
  }
}

static void flush_scroll(struct device *d) {
  if (d->rel_wheel != 0 || d->rel_hwheel != 0) {
    emit("w %ld %d %d\n", d->tag, d->rel_wheel, d->rel_hwheel);
    d->rel_wheel = 0;
    d->rel_hwheel = 0;
  }
}

static void emit_code(struct device *d, int code, int value) {
  int is_kbd_key = (code < 0x100) && (d->type & DEV_KBD);
  int is_btn = is_mouse_button(code) && (d->type & DEV_MOUSE);
  if (!is_kbd_key && !is_btn) return;

  int was = TEST(d->down, code);
  if (was == !!value) return;

  // Preserve event ordering: flush pending mouse deltas before buttons/keys.
  if (is_btn) flush_motion(d);

  d->down[code / 8] ^= 1 << (code % 8);
  for (int i = 0; i < MAX_DEVICES; ++i) {
    if (&devices[i] != d && devices[i].fd >= 0 && TEST(devices[i].down, code)) {
      return;  // still held on another grabbed device
    }
  }
  if (is_btn) {
    emit("b %ld %d %d\n", d->tag, code, value ? 1 : 0);
  } else {
    emit("k %ld %d %d\n", d->tag, code, value ? 1 : 0);
  }
}

static void release_held(struct device *d) {
  for (int code = 0; code < KEY_CNT; ++code) {
    if (TEST(d->down, code)) emit_code(d, code, 0);
  }
  d->rel_x = 0;
  d->rel_y = 0;
  d->rel_wheel = 0;
  d->rel_hwheel = 0;
}

static void report(void) {
  int kbd = 0, mouse = 0;
  for (int i = 0; i < MAX_DEVICES; ++i) {
    if (devices[i].fd >= 0 && devices[i].grabbed) {
      if (devices[i].type & DEV_KBD) ++kbd;
      if (devices[i].type & DEV_MOUSE) ++mouse;
    }
  }
  if (kbd != reported_kbd || mouse != reported_mouse) {
    emit("n %d %d\n", kbd, mouse);
    reported_kbd = kbd;
    reported_mouse = mouse;
  }
}

static void drop(struct device *d) {
  if (d->since) release_held(d);
  close(d->fd);
  d->fd = -1;
  d->grabbed = 0;
  d->since = 0;
  d->until = 0;
}

// After SYN_DROPPED, the kernel's key/button state is the truth: resync every tracked code.
static void resync(struct device *d) {
  unsigned char state[BITS(KEY_CNT)] = {0};
  if (ioctl(d->fd, EVIOCGKEY(sizeof state), state) < 0) {
    drop(d);
    return;
  }
  for (int code = 0; code < KEY_CNT; ++code) {
    emit_code(d, code, TEST(state, code));
  }
}

static void readable(struct device *d) {
  struct input_event ev[64];
  for (int batch = 0; batch < 2 && !failed && now_us() < deadline; ++batch) {
    ssize_t n = read(d->fd, ev, sizeof ev);
    if (n < 0) {
      if (errno != EAGAIN && errno != EINTR) drop(d);
      return;
    }
    if (n == 0) return;
    size_t count = (size_t)n / sizeof *ev;
    for (size_t i = 0; i < count; ++i) {
      if (ev[i].type == EV_SYN && ev[i].code == SYN_DROPPED) {
        d->dropped = 1;
        d->rel_x = 0;
        d->rel_y = 0;
        d->rel_wheel = 0;
        d->rel_hwheel = 0;
        continue;
      }
      if (d->dropped) {
        if (ev[i].type != EV_SYN || ev[i].code != SYN_REPORT) continue;
        d->dropped = 0;
        if (owned(d, &ev[i])) resync(d);
        if (d->fd < 0) return;
        continue;
      }
      if (!owned(d, &ev[i])) continue;

      if (ev[i].type == EV_KEY) {
        if (ev[i].value == 2 || ev[i].code >= KEY_CNT) continue;
        emit_code(d, ev[i].code, ev[i].value);
      } else if (ev[i].type == EV_REL && (d->type & DEV_MOUSE)) {
        switch (ev[i].code) {
          case REL_X:
            d->rel_x += ev[i].value;
            break;
          case REL_Y:
            d->rel_y += ev[i].value;
            break;
          case REL_WHEEL:
            d->rel_wheel += ev[i].value;
            break;
          case REL_HWHEEL:
            d->rel_hwheel += ev[i].value;
            break;
          default:
            // Intentionally ignore REL_WHEEL_HI_RES / REL_HWHEEL_HI_RES to avoid duplicate scrolling.
            break;
        }
      } else if (ev[i].type == EV_SYN && ev[i].code == SYN_REPORT) {
        flush_motion(d);
        flush_scroll(d);
      }
    }
  }
}

static int should_grab(const struct device *d) {
  return session > 0 && grab_mask > 0 && ((d->type & grab_mask) == d->type);
}

static void apply_grabs(void) {
  for (int i = 0; i < MAX_DEVICES; ++i) {
    struct device *d = &devices[i];
    if (failed || now_us() >= deadline) return;
    if (d->fd < 0) continue;
    int want = should_grab(d);
    if (want && !d->grabbed && !any_down(d->fd)) {
      if (ioctl(d->fd, EVIOCGRAB, 1) != 0) continue;
      long long since = now_us();
      if (any_down(d->fd)) {
        // Key/button was pressed between check and grab: leave it to Android and retry shortly.
        if (ioctl(d->fd, EVIOCGRAB, 0) != 0) drop(d);
        continue;
      }
      d->grabbed = 1;
      d->tag = session;
      d->since = since;
      d->until = 0;
      d->dropped = 0;
      d->rel_x = 0;
      d->rel_y = 0;
      d->rel_wheel = 0;
      d->rel_hwheel = 0;
      memset(d->down, 0, sizeof d->down);
    } else if (!want && d->grabbed) {
      if (ioctl(d->fd, EVIOCGRAB, 0) != 0) {
        drop(d);
        continue;
      }
      d->grabbed = 0;
      d->until = now_us();
      readable(d);  // drain events belonging to the ending session
      if (d->fd < 0) continue;
      flush_motion(d);
      flush_scroll(d);
      release_held(d);
      d->since = 0;
    }
  }
  report();
}

static void command(const char *line) {
  long tag = 0;
  long value = 0;
  if (line[0] == 'g' && !session &&
      sscanf(line, "g %ld %ld", &tag, &value) == 2 &&
      tag > 0 && value > 0 && value <= DEV_BOTH) {
    session = tag;
    grab_mask = (int)value;
    next_challenge = now_us();
  } else if (line[0] == 'a' &&
             sscanf(line, "a %ld %ld", &tag, &value) == 2 &&
             tag == session && pending_challenge > 0 && value == pending_challenge) {
    pending_challenge = 0;
    deadline = now_us() + LEASE_MS * 1000LL;
  } else if (line[0] == 'r') {
    failed = 1;
  }
}

static void add(const char *name) {
  if (strncmp(name, "event", 5) != 0) return;
  char node[32];
  snprintf(node, sizeof node, INPUT_DEVICE_DIR "/%s", name);
  for (int i = 0; i < MAX_DEVICES; ++i)
    if (devices[i].fd >= 0 && strcmp(devices[i].node, node) == 0) return;
  int fd = open(node, O_RDONLY | O_NONBLOCK | O_CLOEXEC);
  if (fd < 0) return;
  int clock = CLOCK_MONOTONIC;
  if (ioctl(fd, EVIOCSCLOCKID, &clock) != 0) {
    close(fd);
    return;
  }
  int type = classify_device(fd);
  if (!type) {
    close(fd);
    return;
  }
  for (int i = 0; i < MAX_DEVICES; ++i) {
    if (devices[i].fd >= 0) continue;
    memset(&devices[i], 0, sizeof devices[i]);
    devices[i].fd = fd;
    devices[i].type = type;
    snprintf(devices[i].node, sizeof devices[i].node, "%s", node);
    return;
  }
  close(fd);
}

static void scan(void) {
  DIR *dir = opendir(INPUT_DEVICE_DIR);
  if (!dir) return;
  for (struct dirent *e; (e = readdir(dir));) add(e->d_name);
  closedir(dir);
}

static void run_capture(int control_fd) {
  int flags = fcntl(control_fd, F_GETFL);
  int event_flags = fcntl(event_fd, F_GETFL);
  if (flags < 0 || event_flags < 0 ||
      fcntl(control_fd, F_SETFL, flags | O_NONBLOCK) < 0 ||
      fcntl(event_fd, F_SETFL, event_flags | O_NONBLOCK) < 0) return;

  deadline = now_us() + LEASE_MS * 1000LL;
  for (int i = 0; i < MAX_DEVICES; ++i) devices[i].fd = -1;
  int watch = inotify_init1(IN_NONBLOCK | IN_CLOEXEC);
  if (watch >= 0) inotify_add_watch(watch, INPUT_DEVICE_DIR, IN_CREATE | IN_ATTRIB);
  scan();
  report();
  char line[64];
  size_t len = 0;
  while (!failed && now_us() < deadline) {
    long long now = now_us();
    if (session && !pending_challenge && now >= next_challenge) {
      pending_challenge = ++challenge;
      emit("p %ld %ld\n", session, pending_challenge);
      next_challenge = now + CHALLENGE_MS * 1000LL;
      if (failed) break;
    }
    struct pollfd p[MAX_DEVICES + 2];
    int map[MAX_DEVICES + 2], n = 0;
    p[n] = (struct pollfd){.fd = control_fd, .events = POLLIN};
    map[n++] = -1;
    if (watch >= 0) {
      p[n] = (struct pollfd){.fd = watch, .events = POLLIN};
      map[n++] = -2;
    }
    int waiting = 0;
    for (int i = 0; i < MAX_DEVICES; ++i) {
      if (devices[i].fd < 0) continue;
      waiting |= should_grab(&devices[i]) && !devices[i].grabbed;
      p[n] = (struct pollfd){.fd = devices[i].fd, .events = POLLIN};
      map[n++] = i;
    }
    int timeout = waiting ? 20 : 100;
    if (poll(p, n, timeout) < 0) {
      if (errno == EINTR) continue;
      break;
    }
    if (now_us() >= deadline) break;
    // Process stdin commands first so session transitions settle before further events.
    if (p[0].revents) {
      char buf[256];
      ssize_t r = read(control_fd, buf, sizeof buf);
      if (r <= 0) break;
      for (ssize_t j = 0; j < r; ++j) {
        if (buf[j] != '\n') {
          if (len >= sizeof line - 1) {
            failed = 1;
            break;
          }
          line[len++] = buf[j];
          continue;
        }
        line[len] = 0;
        len = 0;
        command(line);
        if (failed) break;
      }
    }
    for (int k = 1; k < n && !failed && now_us() < deadline; ++k) {
      if (!p[k].revents) continue;
      if (map[k] == -2) {
        char buf[1024] __attribute__((aligned(__alignof__(struct inotify_event))));
        ssize_t r = read(watch, buf, sizeof buf);
        if (r > 0) {
          for (char *q = buf; q < buf + r;) {
            struct inotify_event *e = (struct inotify_event *)q;
            if (e->len) add(e->name);
            q += sizeof *e + e->len;
          }
        }
      } else if (devices[map[k]].fd < 0) {
        continue;
      } else if (p[k].revents & (POLLERR | POLLHUP | POLLNVAL)) {
        drop(&devices[map[k]]);
      } else {
        readable(&devices[map[k]]);
      }
    }
    apply_grabs();
  }
  if (watch >= 0) close(watch);
}

JNIEXPORT void JNICALL
Java_com_limelight_binding_input_evdev_ShizukuInputService_runCapture(
    JNIEnv *env, jclass type, jint control_fd, jint output_fd) {
  (void)env;
  (void)type;
  for (int i = 0; i < MAX_DEVICES; ++i) devices[i].fd = -1;
  event_fd = output_fd;
  run_capture(control_fd);
  for (int i = 0; i < MAX_DEVICES; ++i) {
    if (devices[i].fd >= 0) close(devices[i].fd);
  }
  close(control_fd);
  close(output_fd);
}
