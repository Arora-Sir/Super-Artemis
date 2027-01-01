// SPDX-License-Identifier: GPL-3.0-or-later
//
// libsa_inputgrab.so: standalone executable packaged as a shared library name so Android
// unpacks it into nativeLibraryDir. Run via Shizuku UserService (ADB uid=2000 or root uid=0)
// from ShizukuInputGrabUserService.java.
//
// Derived from tiann/iDroid app/jni/keygrab.c (GPL-3.0-or-later, commit
// 04af0e84fe3f425f5af1dde09d534102bf018dbf) and extended to classify and grab both physical
// keyboards and relative mice (including side buttons XButton1/XButton2 and scroll wheels)
// while strictly skipping EV_ABS devices (touchscreens, styluses, absolute touchpads) so
// tablet touch input always remains usable.
//
// Mixed keyboard+mouse nodes (DEV_BOTH = DEV_KBD | DEV_MOUSE):
//   A node is grabbed only when ALL of its capabilities are enabled in grab_mask:
//     (d->type & grab_mask) == d->type
//   So enabling only keyboard (mask=1) or only mouse (mask=2) leaves a DEV_BOTH composite
//   node ungrabbed, falling back to Android's normal input path so the other half is never
//   swallowed. Both switches enabled (mask=3) grabs DEV_BOTH nodes directly.
//
// Fail-safe guarantees:
//   - Bounded per-poll read batches (MAX_READ_BATCHES) keep stdin release/heartbeat/EOF
//     responsive even under sustained high-polling-rate mouse motion.
//   - stdout is O_NONBLOCK. Relative motion ("m") lines are dropped when the pipe is full;
//     control/key/button/wheel lines use a bounded poll(POLLOUT) timeout (200 ms). Pipe
//     errors (EPIPE/POLLERR) or timeouts trigger emergency_exit(), closing every fd and
//     forcing the kernel to release all EVIOCGRAB holds immediately.
//   - Release checks ioctl(fd, EVIOCGRAB, 0); if releasing fails, close(fd) is called
//     immediately to force the device back to Android.
//   - Heartbeat watchdog: while any device is grabbed, missing "h"/"g"/"r" commands for
//     watchdog_timeout_us (default 3000 ms, override via --watchdog-ms <ms>) triggers
//     emergency_exit().
//
// stdin protocol (one line per command):
//   "g <session> [mask]"  start capture session (>0); mask: 1=keyboard, 2=mouse, 3=both (default 1)
//   "r"                   release all grabbed devices and emit UP for held keys/buttons
//   "h"                   heartbeat ping to keep the watchdog alive
//   EOF                   exit immediately (kernel releases all EVIOCGRAB automatically)
//
// stdout protocol (line-buffered / atomic line writes):
//   "n <kbd_count> <mouse_count>"  grabbed keyboard and mouse counts (on change)
//   "s <session>"                  session confirmation
//   "k <session> <code> <1|0>"     keyboard key down/up (Linux EV_KEY code < 0x100)
//   "b <session> <code> <1|0>"     mouse button down/up (BTN_LEFT/RIGHT/MIDDLE/SIDE/EXTRA/FORWARD/BACK)
//   "m <session> <dx> <dy>"        relative mouse motion accumulated per SYN_REPORT (droppable)
//   "w <session> <vscroll> <hscroll>"  vertical/horizontal scroll accumulated per SYN_REPORT

#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <linux/input.h>
#include <poll.h>
#include <signal.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/inotify.h>
#include <time.h>
#include <unistd.h>

#define MAX_DEVICES 32
#define MAX_READ_BATCHES 4
#define STDOUT_WRITE_TIMEOUT_MS 200
#define DEFAULT_WATCHDOG_MS 3000
#define WATCHDOG_POLL_SLICE_MS 200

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
static long long watchdog_timeout_us = DEFAULT_WATCHDOG_MS * 1000LL;
static long long last_heartbeat_us;

static long long now_us(void) {
  struct timespec t;
  clock_gettime(CLOCK_MONOTONIC, &t);
  return t.tv_sec * 1000000LL + t.tv_nsec / 1000;
}

static void emergency_exit(int code) {
  for (int i = 0; i < MAX_DEVICES; ++i) {
    if (devices[i].fd >= 0) {
      if (devices[i].grabbed) {
        ioctl(devices[i].fd, EVIOCGRAB, 0);
      }
      close(devices[i].fd);
      devices[i].fd = -1;
      devices[i].grabbed = 0;
    }
  }
  _exit(code);
}

static int any_grabbed(void) {
  for (int i = 0; i < MAX_DEVICES; ++i) {
    if (devices[i].fd >= 0 && devices[i].grabbed) return 1;
  }
  return 0;
}

static void write_line(const char *buf, size_t len, int droppable) {
  if (len == 0) return;
  size_t off = 0;
  long long deadline = now_us() + STDOUT_WRITE_TIMEOUT_MS * 1000LL;
  while (off < len) {
    ssize_t w = write(STDOUT_FILENO, buf + off, len - off);
    if (w > 0) {
      off += (size_t)w;
      continue;
    }
    if (w < 0 && errno == EINTR) {
      continue;
    }
    if (w < 0 && (errno == EAGAIN || errno == EWOULDBLOCK)) {
      // Never block or tear a line: if a droppable motion line has written 0 bytes, discard it.
      if (droppable && off == 0) {
        return;
      }
      long long remain_ms = (deadline - now_us()) / 1000LL;
      if (remain_ms <= 0) {
        emergency_exit(2);
      }
      struct pollfd p = {.fd = STDOUT_FILENO, .events = POLLOUT};
      int pr = poll(&p, 1, (int)remain_ms);
      if (pr < 0 && errno == EINTR) {
        continue;
      }
      if (pr <= 0 || (p.revents & (POLLERR | POLLHUP | POLLNVAL))) {
        emergency_exit(2);
      }
      continue;
    }
    // EPIPE or other fatal pipe error: exit immediately so kernel releases grabs.
    emergency_exit(2);
  }
}

static void emit_fmt(int droppable, const char *fmt, ...) {
  char buf[128];
  va_list ap;
  va_start(ap, fmt);
  int n = vsnprintf(buf, sizeof buf, fmt, ap);
  va_end(ap);
  if (n > 0) {
    size_t len = (size_t)n < sizeof buf ? (size_t)n : sizeof buf - 1;
    write_line(buf, len, droppable);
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

static int owned(const struct device *d, const struct input_event *e) {
  long long t = e->input_event_sec * 1000000LL + e->input_event_usec;
  return d->since && t >= d->since && (!d->until || t < d->until);
}

static void flush_motion(struct device *d) {
  if (d->rel_x != 0 || d->rel_y != 0) {
    emit_fmt(1, "m %ld %d %d\n", d->tag, d->rel_x, d->rel_y);
    d->rel_x = 0;
    d->rel_y = 0;
  }
}

static void flush_scroll(struct device *d) {
  if (d->rel_wheel != 0 || d->rel_hwheel != 0) {
    emit_fmt(0, "w %ld %d %d\n", d->tag, d->rel_wheel, d->rel_hwheel);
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

  // Preserve event ordering: flush pending mouse deltas before buttons.
  if (is_btn) flush_motion(d);

  d->down[code / 8] ^= 1 << (code % 8);
  for (int i = 0; i < MAX_DEVICES; ++i) {
    if (&devices[i] != d && devices[i].fd >= 0 && TEST(devices[i].down, code)) {
      return;  // still held on another grabbed device
    }
  }
  if (is_btn) {
    emit_fmt(0, "b %ld %d %d\n", d->tag, code, value ? 1 : 0);
  } else {
    emit_fmt(0, "k %ld %d %d\n", d->tag, code, value ? 1 : 0);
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
    emit_fmt(0, "n %d %d\n", kbd, mouse);
    reported_kbd = kbd;
    reported_mouse = mouse;
  }
}

static void drop(struct device *d) {
  if (d->since) release_held(d);
  if (d->fd >= 0) {
    close(d->fd);
    d->fd = -1;
  }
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

// Reads at most max_batches chunks per call so stdin release/heartbeat/EOF cannot be starved
// by a sustained high-polling-rate mouse.
static void readable(struct device *d, int max_batches) {
  struct input_event ev[64];
  for (int batch = 0; batch < max_batches; ++batch) {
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
  // Composite DEV_BOTH nodes require both switches enabled (mask == 3) so a single-mode grab
  // falls back to Android's input path instead of swallowing the other half of the device.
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
        if (ioctl(d->fd, EVIOCGRAB, 0) < 0) {
          drop(d);
        }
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
      int ungrab_res = ioctl(d->fd, EVIOCGRAB, 0);
      if (ungrab_res < 0) {
        // Force-close descriptor so the kernel releases EVIOCGRAB unconditionally.
        drop(d);
        continue;
      }
      d->grabbed = 0;
      d->until = now_us();
      readable(d, MAX_READ_BATCHES);  // drain bounded tail belonging to the ending session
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
  last_heartbeat_us = now_us();
  if (line[0] == 'h') {
    return;
  }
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
      emit_fmt(0, "s %ld\n", session);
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

int main(int argc, char **argv) {
  signal(SIGPIPE, SIG_IGN);

  for (int i = 1; i + 1 < argc; ++i) {
    if (strcmp(argv[i], "--watchdog-ms") == 0) {
      long ms = strtol(argv[i + 1], NULL, 10);
      if (ms >= 100 && ms <= 60000) {
        watchdog_timeout_us = ms * 1000LL;
      }
      ++i;
    }
  }

  int fl = fcntl(STDOUT_FILENO, F_GETFL, 0);
  if (fl >= 0) {
    fcntl(STDOUT_FILENO, F_SETFL, fl | O_NONBLOCK);
  }

  for (int i = 0; i < MAX_DEVICES; ++i) devices[i].fd = -1;
  last_heartbeat_us = now_us();

  int watch = inotify_init1(IN_NONBLOCK | IN_CLOEXEC);
  if (watch >= 0) inotify_add_watch(watch, "/dev/input", IN_CREATE | IN_ATTRIB);
  scan();
  report();

  char line[64];
  size_t len = 0;
  for (;;) {
    struct pollfd p[MAX_DEVICES + 2];
    int map[MAX_DEVICES + 2], n = 0;
    p[n] = (struct pollfd){.fd = STDIN_FILENO, .events = POLLIN};
    map[n++] = -1;
    if (watch >= 0) {
      p[n] = (struct pollfd){.fd = watch, .events = POLLIN};
      map[n++] = -2;
    }
    int waiting = 0;
    int grabbed_any = 0;
    for (int i = 0; i < MAX_DEVICES; ++i) {
      if (devices[i].fd < 0) continue;
      if (devices[i].grabbed) grabbed_any = 1;
      waiting |= should_grab(&devices[i]) && !devices[i].grabbed;
      p[n] = (struct pollfd){.fd = devices[i].fd, .events = POLLIN};
      map[n++] = i;
    }

    int timeout_ms = -1;
    if (waiting) {
      timeout_ms = 20;
    } else if (grabbed_any || session > 0) {
      long long elapsed_us = now_us() - last_heartbeat_us;
      long long remain_ms = (watchdog_timeout_us - elapsed_us) / 1000LL;
      if (remain_ms <= 0) {
        emergency_exit(3);
      }
      timeout_ms = remain_ms < WATCHDOG_POLL_SLICE_MS ? (int)remain_ms : WATCHDOG_POLL_SLICE_MS;
    }

    if (poll(p, n, timeout_ms) < 0 && errno != EINTR) emergency_exit(1);

    // Process stdin commands first so release/heartbeat/EOF always preempt device events.
    if (p[0].revents) {
      char buf[256];
      ssize_t r = read(STDIN_FILENO, buf, sizeof buf);
      if (r <= 0) {
        emergency_exit(0);  // EOF: exit immediately so kernel releases all EVIOCGRAB.
      }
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

    // Watchdog check: if client stopped sending heartbeats while grabbing, release everything.
    if ((session > 0 || any_grabbed()) && (now_us() - last_heartbeat_us) >= watchdog_timeout_us) {
      emergency_exit(3);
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
        readable(&devices[map[k]], MAX_READ_BATCHES);
      }
    }
    apply_grabs();
  }
}
