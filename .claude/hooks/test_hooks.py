"""Unit tests for hook policy using disposable local Git repositories; no network."""
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from gate import GateError, REVIEWER, check_refs, require_review, run_gate, validate_push
from pre_tool_use import check_command
from review_event import process


class HookTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.git("init", "-b", "main")
        self.git("config", "user.name", "Hook test")
        self.git("config", "user.email", "hook-test@example.invalid")
        self.git("config", "core.hooksPath", ".githooks")
        (self.root / "file.txt").write_text("initial", encoding="utf-8")
        self.git("add", ".")
        self.git("commit", "-m", "initial")
        self.head = self.git("rev-parse", "HEAD")

    def git(self, *args):
        return subprocess.check_output(["git", *args], cwd=self.root, text=True,
                                       stderr=subprocess.DEVNULL).strip()

    def event(self, name, message=""):
        return {"hook_event_name": name, "agent_type": REVIEWER,
                "agent_id": "fixture-agent", "last_assistant_message": message}

    def review(self, verdict):
        process(self.root, self.event("SubagentStart"))
        process(self.root, self.event("SubagentStop", f"REVIEW: {verdict}\nFixture"))

    def handback(self, message, **overrides):
        event = self.event("PostToolUse")
        event.update(tool_name="SubagentHandback", tool_input={"message": message})
        event.update(overrides)
        process(self.root, event)

    def test_handback_pass_waits_for_stop(self):
        process(self.root, self.event("SubagentStart"))
        self.handback("REVIEW: PASS\nActual report")
        with self.assertRaises(GateError):
            require_review(self.root)
        process(self.root, self.event("SubagentStop", "Report delivered."))
        self.assertEqual(self.head, require_review(self.root))

    def test_handback_failure_cannot_be_overridden_by_closing_pass(self):
        process(self.root, self.event("SubagentStart"))
        self.handback("REVIEW: FAIL\nFinding")
        process(self.root, self.event("SubagentStop", "REVIEW: PASS"))
        with self.assertRaises(GateError):
            require_review(self.root)

    def test_handback_from_other_agent_does_not_approve(self):
        process(self.root, self.event("SubagentStart"))
        self.handback("REVIEW: PASS", agent_type="Explore")
        process(self.root, self.event("SubagentStop", "Report delivered."))
        with self.assertRaises(GateError):
            require_review(self.root)

    def test_handback_without_start_is_rejected(self):
        with self.assertRaises(OSError):
            self.handback("REVIEW: PASS")
        with self.assertRaises(GateError):
            require_review(self.root)

    def test_handback_cannot_approve_changed_head(self):
        process(self.root, self.event("SubagentStart"))
        self.handback("REVIEW: PASS")
        self.git("commit", "--allow-empty", "-m", "another commit")
        with self.assertRaises(GateError):
            process(self.root, self.event("SubagentStop", "Report delivered."))
        with self.assertRaises(GateError):
            require_review(self.root)

    def test_missing_review_blocks(self):
        with self.assertRaises(GateError):
            require_review(self.root)
        with self.assertRaises(GateError):
            check_command(self.root, "git push origin main")
        check_command(self.root, 'git commit -m "fix push gate"')
        with self.assertRaises(GateError):
            check_command(self.root, 'git -C "/path with spaces" push origin main')

    def test_failed_review_blocks(self):
        self.review("FAIL")
        with self.assertRaises(GateError):
            require_review(self.root)

    def test_passed_review_approves_only_current_head(self):
        self.review("PASS")
        self.assertEqual(self.head, require_review(self.root))
        check_command(self.root, "git push origin main")
        validate_push(self.root, [f"refs/heads/main {self.head} refs/heads/main {'0' * 40}"])

    def test_new_commit_invalidates_review(self):
        self.review("PASS")
        (self.root / "file.txt").write_text("changed", encoding="utf-8")
        self.git("add", ".")
        self.git("commit", "-m", "changed")
        with self.assertRaises(GateError):
            require_review(self.root)

    def test_dirty_worktree_blocks_even_with_pass(self):
        self.review("PASS")
        (self.root / "file.txt").write_text("changed", encoding="utf-8")
        with self.assertRaises(GateError):
            require_review(self.root)

    def test_review_cannot_approve_commit_changed_during_review(self):
        process(self.root, self.event("SubagentStart"))
        self.git("commit", "--allow-empty", "-m", "another commit")
        with self.assertRaises(GateError):
            process(self.root, self.event("SubagentStop", "REVIEW: PASS"))
        with self.assertRaises(GateError):
            require_review(self.root)

    def test_bypass_is_rejected(self):
        self.review("PASS")
        for command in ["git push --no-verify", "git push --no-verif", "git -c core.hooksPath=/dev/null push",
                        "gh repo create x --private --push"]:
            with self.subTest(command=command), self.assertRaises(GateError):
                check_command(self.root, command)
        check_command(self.root, "git status")

    def test_ref_other_than_head_blocks(self):
        with self.assertRaises(GateError):
            check_refs([f"refs/heads/old {'1' * 40} refs/heads/old {'0' * 40}"], self.head)

    def test_quality_gate_failure_blocks(self):
        with patch("gate.subprocess.run") as command:
            command.return_value.returncode = 1
            with self.assertRaises(GateError):
                run_gate(self.root)

    def test_missing_git_hook_configuration_blocks(self):
        self.review("PASS")
        self.git("config", "--unset", "core.hooksPath")
        with self.assertRaises(GateError):
            check_command(self.root, "git push origin main")


if __name__ == "__main__":
    unittest.main()
