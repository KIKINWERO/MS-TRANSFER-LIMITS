"""Native Git pre-push entry point: inspect candidate refs, then execute the gate."""
import sys

from gate import ROOT, GateError, run_gate, validate_push

if __name__ == "__main__":
    try:
        validate_push(ROOT, sys.stdin)
        run_gate(ROOT)
    except (GateError, OSError, ValueError) as exc:
        print(f"Push blocked: {exc}", file=sys.stderr)
        sys.exit(1)
