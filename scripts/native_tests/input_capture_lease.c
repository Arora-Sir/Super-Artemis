// Runs the real worker with pipes and no physical devices.
#include <assert.h>
#include <signal.h>
#include <sys/wait.h>

#define INPUT_DEVICE_DIR "/dev/null"
#include "../../app/src/main/jni/shizuku_inputgrab/inputgrab.c"

struct worker {
  pid_t pid;
  int control;
  FILE *events;
};

static struct worker start_worker(int block_output) {
  int control[2];
  int events[2];
  assert(pipe(control) == 0);
  assert(pipe(events) == 0);
  if (block_output) {
    assert(fcntl(events[1], F_SETFL, O_NONBLOCK) == 0);
    char buffer[512] = {0};
    while (write(events[1], buffer, sizeof buffer) > 0) {}
    assert(errno == EAGAIN);
  }
  pid_t pid = fork();
  assert(pid >= 0);
  if (pid == 0) {
    close(control[1]);
    close(events[0]);
    Java_com_limelight_binding_input_evdev_ShizukuInputService_runCapture(
        NULL, NULL, control[0], events[1]);
    _exit(0);
  }
  close(control[0]);
  close(events[1]);
  struct worker worker = {pid, control[1], fdopen(events[0], "r")};
  assert(worker.events != NULL);
  return worker;
}

static void write_command(int fd, const char *line) {
  size_t len = strlen(line);
  assert(write(fd, line, len) == (ssize_t)len);
}

static void expect_line(FILE *events, const char *line) {
  char actual[64];
  assert(fgets(actual, sizeof actual, events) != NULL);
  assert(strcmp(actual, line) == 0);
}

static void expect_exit(struct worker worker, int ms) {
  long long until = now_us() + ms * 1000LL;
  int status;
  int result;
  do {
    result = waitpid(worker.pid, &status, WNOHANG);
    if (result == 0) usleep(5000);
  } while (result == 0 && now_us() < until);
  if (result == 0) {
    kill(worker.pid, SIGKILL);
    waitpid(worker.pid, NULL, 0);
  }
  assert(result == worker.pid);
  assert(WIFEXITED(status) && WEXITSTATUS(status) == 0);
  if (worker.control >= 0) close(worker.control);
  fclose(worker.events);
}

int main(void) {
  alarm(12);
  struct worker worker = start_worker(0);
  expect_line(worker.events, "n 0 0\n");
  write_command(worker.control, "g 7 1\n");
  expect_line(worker.events, "p 7 1\n");
  write_command(worker.control, "a 7 1\n");
  expect_line(worker.events, "p 7 2\n");
  write_command(worker.control, "a 7 1\na 8 2\n");
  expect_exit(worker, 2200);

  worker = start_worker(0);
  expect_line(worker.events, "n 0 0\n");
  write_command(worker.control, "g 8 3\n");
  expect_line(worker.events, "p 8 1\n");
  close(worker.control);
  worker.control = -1;
  expect_exit(worker, 600);

  worker = start_worker(1);
  expect_exit(worker, 600);
  puts("PASS input capture lease, stale acknowledgments, EOF and full event pipe");
  return 0;
}
