"""Create a receipt only for a completed review of the unchanged, clean commit."""
import hashlib
import json
import sys

from gate import GateError, REVIEWER, ROOT, clean_head, git_file, receipt_path, write_json


def process(root, event):
    if event.get("agent_type") != REVIEWER:
        return
    agent_id = event.get("agent_id")
    if not isinstance(agent_id, str) or not agent_id:
        raise GateError("Reviewer agent_id is missing.")
    suffix = hashlib.sha256(agent_id.encode()).hexdigest()[:24]
    start_path = git_file(root, f"transfer-limits-review-start-{suffix}.json")
    receipt = receipt_path(root)
    if event.get("hook_event_name") == "SubagentStart":
        receipt.unlink(missing_ok=True)
        start_path.unlink(missing_ok=True)
        write_json(start_path, {"head": clean_head(root)})
    elif event.get("hook_event_name") == "SubagentStop":
        receipt.unlink(missing_ok=True)
        try:
            start = json.loads(start_path.read_text(encoding="utf-8"))
            final_message = event.get("last_assistant_message", "")
            first_line = final_message.splitlines()[0].strip() if final_message else ""
            head = clean_head(root)
            if start.get("head") != head:
                raise GateError("The commit changed during review.")
            if first_line == "REVIEW: PASS":
                write_json(receipt, {"head": head, "verdict": "PASS", "agent": REVIEWER,
                                     "agent_id": agent_id})
                print("Review PASS recorded for " + head)
            else:
                print("Review did not pass; push remains blocked.", file=sys.stderr)
        finally:
            start_path.unlink(missing_ok=True)


if __name__ == "__main__":
    try:
        process(ROOT, json.load(sys.stdin))
    except (GateError, OSError, ValueError, TypeError) as exc:
        print(f"Review gate: {exc}", file=sys.stderr)
        sys.exit(2)
