"""Finds personal data in what a push would publish, before it is published.

The pre-push hook runs it on the commits being pushed. Run by hand, it reads each commit that no origin branch has yet,
plus the staged changes. It checks the commit identities, the messages, every added line and every file name. With the
all flag it reads every tracked file instead, where upstream's own addresses show up as findings. Exit code 0 is clean,
1 lists each finding with its file and line, and 2 means a rule no longer catches its own sample.

Keep private words (a surname, a device serial, an internal project name) in .public-scan-words at the repository root,
one regular expression per line. Git ignores that file. A line that is safe on purpose takes the text public-scan: allow.
"""
import argparse
import pathlib
import re
import socket
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
WORDS_FILE = ROOT / ".public-scan-words"
ALLOW = "public-scan: allow"

# The last address is upstream's public support inbox, which every translation of the app carries
PUBLIC_EMAIL = re.compile(
    r"@users\.noreply\.github\.com$|@example\.(com|org|net)$|^noreply@(github|anthropic)\.com$"
    r"|^contact@mohitarora\.me$|\.(png|jpg|svg|webp)$|^artemistics\.logs@gmail\.com$", re.I)
# Loopback, masks, documentation ranges and the Android emulator's own network say nothing about anyone
SAFE_ADDRESS = re.compile(r"^(0\.0\.0\.0|127\.|255\.|10\.0\.2\.|192\.0\.2\.|198\.51\.100\.|203\.0\.113\.)")
EMPTY_MAC = re.compile(r"(?i)^(00[:-]){5}00$|^(ff[:-]){5}ff$")
# Logs, device captures, signing keys and local notes are never published, whatever they contain
PRIVATE_FILE = re.compile(
    r"(?i)(^|/)(docs/(logs|images|screenshots)/|bugs/|logs/|HANDOFF\.md$|PROJECT_TRACKER\.md$|FUTURE_WORK\.md$"
    r"|backup\.tar$|ui(_\w+)?\.xml$)|\.(log|jks|keystore|pem|p12|sabackup)$|\.local\.md$")

# Each rule is a name, a pattern, the matches that are fine and the file types it reads (None reads all)
RULES = [
    ("email address", r"[\w.+-]+@[\w-]+(?:\.[\w-]+)+", PUBLIC_EMAIL, None),
    ("IP address", r"(?<![\w.])(?:(?:25[0-5]|2[0-4]\d|1?\d?\d)\.){3}(?:25[0-5]|2[0-4]\d|1?\d?\d)(?!\w|\.\d|/\d)",
     SAFE_ADDRESS, None),
    ("MAC address", r"(?i)(?<![\w:-])[0-9a-f]{2}([:-])(?:[0-9a-f]{2}\1){4}[0-9a-f]{2}(?![\w:-])", EMPTY_MAC, None),
    ("tailnet name", r"(?i)\b[\w-]+\.ts\.net\b", None, None),
    ("personal path",
     r"\b[A-Za-z]:[\\/]{1,2}Users[\\/]{1,2}(?!Public\b)\w+|\b[D-Z]:\\{1,2}\w+\\"
     r"|(?<![\w./])/(?:[c-z]/[A-Z]\w*|Users/\w+|home/(?!runner\b)\w+)/", None, None),
    ("device serial", r"\bR(?=[0-9A-Z]*\d)[0-9A-Z]{10}\b", None, None),
    ("phone number", r"(?<![\w.])\+\d{1,3}[ -]?\d{4,5}[ -]?\d{5,6}(?!\w)", None, None),
    ("pairing id or uuid", r"(?i)\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\b", None,
     (".md", ".txt")),
    ("private key or token",
     r"BEGIN (?:[A-Z]+ )?PRIVATE KEY|\bgh[pousr]_[A-Za-z0-9]{20,}|\bgithub_pat_\w{20,}|\bAKIA[0-9A-Z]{16}\b"
     r"|\bAIza[\w-]{35}|\bsk-[A-Za-z0-9_-]{20,}|\bxox[baprs]-[A-Za-z0-9-]{10,}", None, None),
]

# The samples are joined at run time, so this file never reports itself
SAMPLES = {
    "email address": "someone" + "@" + "mail.test",
    "IP address": "host 100.101" + ".102.103.",
    "MAC address": "aa:bb:cc" + ":dd:ee:ff",
    "tailnet name": "box.tail1234" + ".ts.net",
    "personal path": "C:" + "\\Users\\someone\\file",
    "device serial": "R52X" + "00ABCDE",
    "phone number": "call +91 " + "9876543210",
    "pairing id or uuid": "123e4567-e89b-12d3" + "-a456-426614174000",
    "private key or token": "ghp_" + "a" * 36,
}


def git(*args):
    command = ["git", "-C", str(ROOT), "-c", "core.quotepath=off", *args]
    return subprocess.run(command, capture_output=True, check=True).stdout.decode("utf-8", "replace")


def build_rules():
    rules = [(name, re.compile(pattern), fine, types) for name, pattern, fine, types in RULES]
    host = socket.gethostname()
    if len(host) > 3:
        rules.append(("this computer's name", re.compile(re.escape(host), re.I), None, None))
    if WORDS_FILE.exists():
        for word in WORDS_FILE.read_text(encoding="utf-8").splitlines():
            if word.strip() and not word.startswith("#"):
                rules.append(("private word", re.compile(word.strip(), re.I), None, None))
    return rules


def check_line(rules, where, path, text, found):
    if ALLOW in text:
        return
    for name, pattern, fine, types in rules:
        if types and not path.endswith(types):
            continue
        for match in pattern.finditer(text):
            if not (fine and fine.search(match.group(0))):
                found.append(f"{where}: {name}: {text.strip()[:140]}")
                break


def check_name(path, found):
    if PRIVATE_FILE.search(path):
        found.append(f"{path}: this kind of file is never published")


def check_patch(rules, patch, label, found):
    """Checks the added lines of a unified diff, keeping the file and line number for each one."""
    path, number, in_hunk = None, 0, False
    for line in patch.split("\n"):
        if line.startswith("diff --git "):
            in_hunk = False
        elif not in_hunk and line.startswith("+++ "):
            path = line[6:].rstrip("\t\r") if line.startswith("+++ b/") else None
        elif line.startswith("@@"):
            number = int(re.search(r"\+(\d+)", line).group(1))
            in_hunk = True
        elif in_hunk and line.startswith("+") and path:
            check_line(rules, f"{path}:{number} ({label})", path, line[1:], found)
            number += 1
        elif in_hunk and line.startswith(" "):
            number += 1


def check_push(rules, revs, found):
    """Checks what a push would publish. Without named commits it also checks what the next commit would add."""
    owner = git("config", "user.name").strip()
    commits = git("rev-list", *(revs or ["HEAD"]), "--not", "--remotes=origin").split()
    for commit in commits:
        short = commit[:8]
        author, author_mail, committer, committer_mail, message = git(
            "show", "-s", "--format=%an%x00%ae%x00%cn%x00%ce%x00%B", commit).split("\x00", 4)
        # NOTE: Commits taken from upstream keep their authors, so only the owner's own identity is checked
        for role, name, mail in (("author", author, author_mail), ("committer", committer, committer_mail)):
            if name == owner and not PUBLIC_EMAIL.search(mail):
                found.append(f"{short}: {role} email is not a public address: {mail}")
        for line in message.split("\n"):
            check_line(rules, f"{short} message", "message.txt", line, found)
        options = ("--format=", "--no-color", "--no-ext-diff", "--no-textconv", "--diff-merges=first-parent")
        check_patch(rules, git("show", *options, commit), short, found)
        for path in git("show", "--format=", "--name-only", "--diff-filter=AMR", "--diff-merges=first-parent", commit).split("\n"):
            if path:
                check_name(path, found)
    if revs:
        return f"{len(commits)} commits being pushed"
    check_patch(rules, git("diff", "--cached", "--no-color", "--no-ext-diff", "--no-textconv"), "staged", found)
    for path in git("diff", "--cached", "--name-only", "--diff-filter=AMR").split("\n"):
        if path:
            check_name(path, found)
    return f"{len(commits)} unpushed commits and the staged changes"


def check_tree(rules, found):
    paths = [p for p in git("ls-files", "-z").split("\x00") if p]
    for path in paths:
        check_name(path, found)
        file = ROOT / path
        if not file.is_file():
            continue
        data = file.read_bytes()
        if b"\x00" in data:
            continue
        for number, line in enumerate(data.decode("utf-8", "replace").split("\n"), 1):
            check_line(rules, f"{path}:{number}", path, line, found)
    return f"{len(paths)} tracked files"


def main():
    parser = argparse.ArgumentParser(description="Find personal data before it is published.")
    parser.add_argument("--all", action="store_true", help="read every tracked file, not only what a push would add")
    parser.add_argument("revs", nargs="*", help="commits about to be pushed, which the pre-push hook passes in")
    args = parser.parse_args()
    sys.stdout.reconfigure(errors="replace")

    rules = build_rules()
    blind = [name for name, pattern, fine, _ in rules if name in SAMPLES
             and not any(not (fine and fine.search(m.group(0))) for m in pattern.finditer(SAMPLES[name]))]
    if blind:
        print("These rules no longer catch their sample: " + ", ".join(blind))
        return 2

    found = []
    scope = check_tree(rules, found) if args.all else check_push(rules, args.revs, found)
    found = list(dict.fromkeys(found))
    for finding in found:
        print(finding)
    print(f"Scanned {scope}: {len(found) or 'no'} findings.")
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main())
