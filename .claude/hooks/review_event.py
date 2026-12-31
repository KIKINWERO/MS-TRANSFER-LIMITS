"""Create a receipt only for a completed review of the unchanged, clean commit."""
import hashlib
import json
import sys

from gate import GateError, REVIEWER, ROOT, clean_head, git_file, receipt_path, write_json


def first_line(message):
    if not isinstance(message, str) or not message:
        return ""
    return message.splitlines()[0].strip()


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
    elif (event.get("hook_event_name") == "PostToolUse"
          and event.get("tool_name") == "SubagentHandback"):
        # In auto mode, modern Claude Code delivers the report through this tool.
        # Store only the verdict for this started agent; do not approve until Stop.
        start = json.loads(start_path.read_text(encoding="utf-8"))
        if start.get("head") != clean_head(root):
            raise GateError("The commit changed during review.")
        message = event.get("tool_input", {}).get("message")
        start["handback_verdict"] = first_line(message)
        write_json(start_path, start)
    elif event.get("hook_event_name") == "SubagentStop":
        receipt.unlink(missing_ok=True)
        try:
            start = json.loads(start_path.read_text(encoding="utf-8"))
            verdict = start.get("handback_verdict",
                                first_line(event.get("last_assistant_message")))
            # An explicit final FAIL must never be overridden by an earlier report.
            if first_line(event.get("last_assistant_message")) == "REVIEW: FAIL":
                verdict = "REVIEW: FAIL"
            head = clean_head(root)
            if start.get("head") != head:
                raise GateError("The commit changed during review.")
            if verdict == "REVIEW: PASS":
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
