"""Synthetic checks for source compression and preservation of known usage."""
from pathlib import Path
import importlib.util
import json
import sys
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

SPEC = importlib.util.spec_from_file_location("trace_sync", Path(__file__).with_name("sync_vibe_trace.py"))
sync = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(sync)


def event(kind, payload):
    return {"type": kind, "timestamp": "2026-01-02T00:00:00Z", "payload": payload}


def usage(owner, turn, response, tokens):
    return event("token_usage_record", {
        "thread_id": owner, "turn_id": turn, "root_turn_id": "tracked-turn",
        "response_id": response,
        "usage": {"input_tokens": tokens, "output_tokens": 2, "total_tokens": tokens + 2},
        "turn_token_usage": {"total_tokens": 999999},
    })


def message(role, text):
    return event("response_item", {"type": "message", "role": role,
        "content": [{"type": "input_text" if role == "user" else "output_text", "text": text}]})


def root_rows():
    return [event("session_meta", {"id": "project-root"}),
            event("turn_context", {"turn_id": "tracked-turn", "root_turn_id": "tracked-turn", "model": "fixture"}),
            message("user", "TRACKING START"), usage("project-root", "tracked-turn", "root-response", 10)]


def child_rows():
    return [event("session_meta", {"id": "helper", "parent_thread_id": "project-root",
                                  "timestamp": "2025-01-01T00:00:00Z"}),
            # A forked parent usage record must never become helper usage.
            usage("project-root", "tracked-turn", "root-response", 10),
            event("turn_context", {"turn_id": "helper-turn", "root_turn_id": "tracked-turn", "model": "fixture"}),
            message("assistant", "Synthetic helper result."), usage("helper", "helper-turn", "helper-response", 20)]


REGISTRY = {
    "root_thread_id": "project-root",
    "tracking_start": {"user_message_prefix": "TRACKING START", "root_turn_id": "tracked-turn",
                       "timestamp_utc": "2026-01-02T00:00:00Z"},
    "turn_stages": {"tracked-turn": {"stage_id": "ST-00", "work_id": "fixture"}},
}


def save(path, rows, compressed=False):
    path.parent.mkdir(parents=True, exist_ok=True)
    text = "".join(json.dumps(row) + "\n" for row in rows)
    if compressed:
        with sync.load_zstd().open(path, "wt", encoding="utf-8") as stream:
            stream.write(text)
    else:
        path.write_text(text, encoding="utf-8")


class TraceCompressionTest(unittest.TestCase):
    def setUp(self):
        self.temporary = TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.base = Path(self.temporary.name)
        self.sessions = self.base / "sessions"
        self.sessions.mkdir()
        self.root = self.sessions / "rollout-project-root.jsonl"
        save(self.root, root_rows())

    def require_compression(self):
        try:
            sync.load_zstd()
        except SystemExit:
            self.skipTest("Install the optional trace-requirements.txt to test actual compression")

    def test_raw_collection_does_not_require_compression_dependency(self):
        with patch.object(sync, "load_zstd", side_effect=SystemExit("not installed")):
            result = sync.collect(REGISTRY, self.sessions)
        self.assertEqual(1, len(result[1]))

    def test_raw_and_compressed_copies_deduplicate_usage_and_conversation(self):
        self.require_compression()
        save(self.sessions / "rollout-project-root.jsonl.zst", root_rows(), compressed=True)
        save(self.sessions / "helper.jsonl", child_rows())
        save(self.sessions / "helper.jsonl.zst", child_rows(), compressed=True)
        result = sync.collect(REGISTRY, self.sessions)
        self.assertEqual(2, len(result[1]))
        self.assertEqual(2, len(result[0]))
        self.assertEqual(2, len(result[4]))
        self.assertEqual(34, sum(r["usage"]["total_tokens"] for r in result[1]))
        self.assertTrue(all(not row["source_file"].endswith(".zst") for row in result[1]))

    def test_old_helper_in_compressed_archive_is_included_for_its_tracked_turn(self):
        self.require_compression()
        save(self.base / "archived_sessions/helper.jsonl.zst", child_rows(), compressed=True)
        result = sync.collect(REGISTRY, self.sessions)
        self.assertEqual({"project-root", "helper"}, {r["thread_id"] for r in result[1]})
        self.assertEqual(2, len(result[4]))

    def test_missing_compression_dependency_fails_before_any_export_is_replaced(self):
        compressed = self.sessions / "helper.jsonl.zst"
        compressed.write_bytes(b"compressed fixture is deliberately not read")
        output = self.base / "exports"
        output.mkdir()
        previous = output / "usage.jsonl"
        previous.write_text("previously observed ledger", encoding="utf-8")
        registry = self.base / "registry.json"
        registry.write_text(json.dumps(REGISTRY), encoding="utf-8")
        with patch.object(sync, "OUT", output), patch.object(sync, "load_zstd", side_effect=SystemExit("missing dependency")), \
                patch.object(sys, "argv", ["sync", "--registry", str(registry), "--sessions-dir", str(self.sessions)]):
            with self.assertRaisesRegex(SystemExit, "missing dependency"):
                sync.main()
        self.assertEqual("previously observed ledger", previous.read_text(encoding="utf-8"))
        self.assertEqual([previous], list(output.iterdir()))

    def test_disappeared_known_response_blocks_replacement(self):
        output = self.base / "exports"
        output.mkdir()
        previous = output / "usage.jsonl"
        previous.write_text(json.dumps({"thread_id": "helper", "response_id": "known-response"}) + "\n", encoding="utf-8")
        content = previous.read_bytes()
        with patch.object(sync, "OUT", output):
            with self.assertRaisesRegex(SystemExit, "previously observed responses are missing"):
                sync.write_outputs(REGISTRY, sync.collect(REGISTRY, self.sessions))
        self.assertEqual(content, previous.read_bytes())

    def test_corrupt_compressed_source_does_not_replace_exports(self):
        self.require_compression()
        (self.sessions / "broken.jsonl.zst").write_bytes(b"not a zstandard stream")
        output = self.base / "exports"
        output.mkdir()
        previous = output / "usage.jsonl"
        previous.write_bytes(b"previous ledger")
        with patch.object(sync, "OUT", output):
            with self.assertRaises(Exception):
                sync.write_outputs(REGISTRY, sync.collect(REGISTRY, self.sessions))
        self.assertEqual(b"previous ledger", previous.read_bytes())
        self.assertEqual([previous], list(output.iterdir()))


if __name__ == "__main__":
    unittest.main()
