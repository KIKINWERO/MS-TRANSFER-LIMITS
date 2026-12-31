"""Shared, fail-closed policy for local Git and Claude Code hooks."""
import json
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
REVIEWER = "quality-security-reviewer"


class GateError(Exception):
    """A required gate was not satisfied."""


def git(root, *args):
    result = subprocess.run(
        ["git", *args], cwd=root, text=True, capture_output=True, check=False
    )
    if result.returncode:
        raise GateError(result.stderr.strip() or "Git command failed")
    return result.stdout.strip()


def clean_head(root):
    if git(root, "status", "--porcelain", "--untracked-files=normal"):
        raise GateError("Commit all changes before requesting review or pushing.")
    return git(root, "rev-parse", "HEAD")


def git_file(root, filename):
    return Path(git(root, "rev-parse", "--path-format=absolute", "--git-path", filename))


def receipt_path(root):
    return git_file(root, "transfer-limits-review.json")


def write_json(path, data):
    temporary = path.with_suffix(".tmp")
    temporary.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")
    temporary.replace(path)


def require_review(root):
    head = clean_head(root)
    try:
        receipt = json.loads(receipt_path(root).read_text(encoding="utf-8"))
    except (OSError, ValueError) as exc:
        raise GateError("Missing review. Invoke quality-security-reviewer in Claude Code.") from exc
    if receipt.get("head") != head or receipt.get("verdict") != "PASS" or receipt.get("agent") != REVIEWER:
        raise GateError("Review does not approve the current commit. Request a new review.")
    return head


def require_installed(root):
    if git(root, "config", "--get", "core.hooksPath") != ".githooks":
        raise GateError("Install Git hooks: bash scripts/install-hooks.sh")


def check_refs(lines, head):
    # Limit pushes to the reviewed current HEAD; no unreviewed branches/tags or deletions.
    for line in lines:
        fields = line.split()
        if len(fields) != 4 or fields[1] != head:
            raise GateError("Only the reviewed current HEAD may be pushed.")


def validate_push(root, lines):
    require_installed(root)
    head = require_review(root)
    check_refs(lines, head)


def run_gate(root):
    status = subprocess.run(["bash", "scripts/quality-gate.sh"], cwd=root, check=False)
    if status.returncode:
        raise GateError("Quality gate failed. Fix the errors before pushing.")
