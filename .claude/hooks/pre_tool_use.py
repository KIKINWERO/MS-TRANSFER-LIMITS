"""Reject obvious Git push bypasses before Claude Code executes Bash."""
import json
import re
import shlex
import sys

from gate import GateError, ROOT, require_installed, require_review

GH_PUSH = re.compile(r"\bgh\b[^\n;&|]*\brepo\s+create\b[^\n;&|]*--push\b", re.IGNORECASE)
BYPASS = re.compile(r"--no-v(?:e(?:r(?:i(?:f(?:y)?)?)?)?)?\b|core\.hooksPath|\bGIT_CONFIG_(?:COUNT|KEY_\d+|VALUE_\d+)", re.IGNORECASE)
GIT_OPTIONS_WITH_VALUE = {"-C", "-c", "--git-dir", "--work-tree", "--namespace",
                          "--config-env", "--super-prefix"}


def is_git_push(command):
    lexer = shlex.shlex(command, posix=True, punctuation_chars=";&|()")
    lexer.whitespace_split = True
    tokens = list(lexer)
    for index, token in enumerate(tokens):
        if token.replace("\\", "/").rsplit("/", 1)[-1].lower() not in {"git", "git.exe"}:
            continue
        position = index + 1
        while position < len(tokens) and tokens[position].startswith("-"):
            option = tokens[position]
            position += 2 if option in GIT_OPTIONS_WITH_VALUE else 1
        if position < len(tokens) and tokens[position] == "push":
            return True
    return False


def check_command(root, command):
    if GH_PUSH.search(command):
        raise GateError("Create the remote without --push; then use a normal git push.")
    if is_git_push(command):
        if BYPASS.search(command):
            raise GateError("Do not bypass Git hooks.")
        require_installed(root)
        require_review(root)


if __name__ == "__main__":
    try:
        event = json.load(sys.stdin)
        if event.get("tool_name") == "Bash":
            check_command(ROOT, event["tool_input"]["command"])
    except (GateError, OSError, ValueError, KeyError, TypeError) as exc:
        print(f"Push blocked: {exc}", file=sys.stderr)
        sys.exit(2)  # Claude Code PreToolUse blocking exit.
