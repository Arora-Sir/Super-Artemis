// SPDX-License-Identifier: GPL-3.0-or-later
//
// libsa_inputgrab.so: standalone executable packaged as a shared library name so Android
// unpacks it into nativeLibraryDir. Run via Shizuku (uid=2000) from ShizukuInputCapture.java.
//
// Derived from tiann/iDroid app/jni/keygrab.c (GPL-3.0-or-later) and extended to classify
// and grab both physical keyboards and relative mice (including side buttons XButton1/XButton2
// and scroll wheels) while strictly skipping EV_ABS devices (touchscreens, styluses, absolute
// touchpads) so tablet touch input always remains usable.
//
// stdin protocol (one line per command):
//   "g <session> [mask]"  start capture session (>0); mask: 1=keyboard, 2=mouse, 3=both (default 1)
//   "r"                   release all grabbed devices and emit UP for held keys/buttons
//   EOF                   exit immediately (kernel releases all EVIOCGRAB automatically)
//
// stdout protocol (line-buffered):
//   "n <kbd_count> <mouse_count>"  grabbed keyboard and mouse counts (on change)
//   "s <session>"                  session confirmation
//   "k <session> <code> <1|0>"     keyboard key down/up (Linux EV_KEY code < 0x100)
//   "b <session> <code> <1|0>"     mouse button down/up (BTN_LEFT/RIGHT/MIDDLE/SIDE/EXTRA/FORWARD/BACK)
//   "m <session> <dx> <dy>"        relative mouse motion accumulated per SYN_REPORT
//   "w <session> <vscroll> <hscroll>"  vertical/horizontal scroll accumulated per SYN_REPORT

#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <linux/input.h>
#include <poll.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/inotify.h>
#include <time.h>
#include <unistd.h>

#define MAX_DEVICES 32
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
    if (ioctl(fd, EVIOCGBIT(EV_REL, sizeof rel), rel) >= 0) {
      if (TEST(rel, REL_X) && TEST(rel, REL_Y) && TEST(keys, BTN_LEFT)) {
        type |= DEV_MOUSE;
      }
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
    printf("m %ld %d %d\n", d->tag, d->rel_x, d->rel_y);
    d->rel_x = 0;
    d->rel_y = 0;
  }
}

static void flush_scroll(struct device *d) {
  if (d->rel_wheel != 0 || d->rel_hwheel != 0) {
    printf("w %ld %d %d\n", d->tag, d->rel_wheel, d->rel_hwheel);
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
    printf("b %ld %d %d\n", d->tag, code, value ? 1 : 0);
  } else {
    printf("k %ld %d %d\n", d->tag, code, value ? 1 : 0);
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
    printf("n %d %d\n", kbd, mouse);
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
  if (ioctl(d->fd, EVIOCGKEY(sizeof state), state) < 0) return;
  for (int code = 0; code < KEY_CNT; ++code) {
    emit_code(d, code, TEST(state, code));
  }
}

static void readable(struct device *d) {
  struct input_event ev[64];
  for (;;) {
    ssize_t n = read(d->fd, ev, sizeof ev);
    if (n < 0) {
      if (errno == ENODEV) drop(d);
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
    if (d->fd < 0) continue;
    int want = should_grab(d);
    if (want && !d->grabbed && !any_down(d->fd)) {
      if (ioctl(d->fd, EVIOCGRAB, 1) != 0) continue;
      long long since = now_us();
      if (any_down(d->fd)) {
        // Key/button was pressed between check and grab: leave it to Android and retry shortly.
        ioctl(d->fd, EVIOCGRAB, 0);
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
      ioctl(d->fd, EVIOCGRAB, 0);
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
  if (line[0] == 'g' && line[1] == ' ') {
    char *end = NULL;
    long n = strtol(line + 2, &end, 10);
    if (n <= 0) return;
    int mask = DEV_KBD;
    if (end) {
      while (*end == ' ') ++end;
      if (*end != '\0') {
        long m = strtol(end, NULL, 10);
        mask = (int)(m & DEV_BOTH);
      }
    }
    if (session) {
      // End previous session cleanly before starting a new one.
      session = 0;
      grab_mask = 0;
      apply_grabs();
    }
    if (mask > 0) {
      session = n;
      grab_mask = mask;
      printf("s %ld\n", session);
      apply_grabs();
    }
  } else if (line[0] == 'r') {
    session = 0;
    grab_mask = 0;
    apply_grabs();
  }
}

static void add(const char *name) {
  if (strncmp(name, "event", 5) != 0) return;
  char node[32];
  snprintf(node, sizeof node, "/dev/input/%s", name);
  for (int i = 0; i < MAX_DEVICES; ++i)
    if (devices[i].fd >= 0 && strcmp(devices[i].node, node) == 0) return;
  int fd = open(node, O_RDONLY | O_NONBLOCK | O_CLOEXEC);
  if (fd < 0) return;
  int clock = CLOCK_MONOTONIC;
  ioctl(fd, EVIOCSCLOCKID, &clock);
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
  DIR *dir = opendir("/dev/input");
  if (!dir) return;
  for (struct dirent *e; (e = readdir(dir));) add(e->d_name);
  closedir(dir);
}

int main(void) {
  setvbuf(stdout, NULL, _IOLBF, 0);
  for (int i = 0; i < MAX_DEVICES; ++i) devices[i].fd = -1;
  int watch = inotify_init1(IN_NONBLOCK | IN_CLOEXEC);
  if (watch >= 0) inotify_add_watch(watch, "/dev/input", IN_CREATE | IN_ATTRIB);
  scan();
  report();
  char line[64];
  size_t len = 0;
  for (;;) {
    struct pollfd p[MAX_DEVICES + 2];
    int map[MAX_DEVICES + 2], n = 0;
    p[n] = (struct pollfd){.fd = 0, .events = POLLIN};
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
    if (poll(p, n, waiting ? 20 : -1) < 0 && errno != EINTR) return 1;
    // Process stdin commands first so session transitions settle before further events.
    if (p[0].revents) {
      char buf[256];
      ssize_t r = read(0, buf, sizeof buf);
      if (r <= 0) return 0;  // EOF: exit immediately so kernel releases all EVIOCGRAB.
      for (ssize_t j = 0; j < r; ++j) {
        if (buf[j] != '\n') {
          if (len < sizeof line - 1) line[len++] = buf[j];
          continue;
        }
        line[len] = 0;
        len = 0;
        command(line);
      }
    }
    for (int k = 1; k < n; ++k) {
      if (!p[k].revents) continue;
      if (map[k] == -2) {
        char buf[1024] __attribute__((aligned(__alignof__(struct inotify_event))));
        ssize_t r;
        while ((r = read(watch, buf, sizeof buf)) > 0) {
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
}
