import datetime
import io
import json
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import community_status as cs  # noqa: E402

NOW = datetime.datetime(2027, 1, 4, 12, tzinfo=datetime.timezone.utc)


class CommunityStatusTest(unittest.TestCase):
    def test_the_address_is_the_apps(self):
        self.assertIsNotNone(cs.target(cs.SERVER.read_text(encoding="utf-8")))
        self.assertIsNone(cs.target('address = "https://PROJECT-REFERENCE.supabase.co", key = "sb_publishable_PLACEHOLDER"'))

    def ask(self, *answers):
        left, asked = list(answers), []

        def opener(request, timeout):
            asked.append(request)
            a = left.pop(0)
            if isinstance(a, Exception):
                raise a
            return io.BytesIO(a)
        return cs.ask("https://db.example.org", "k", opener, lambda n: None), asked

    def test_only_a_plain_yes_opens(self):
        self.assertTrue(self.ask(b'{"report": true}')[0])
        for no in (b'{"report": false}', b'{"report": "true"}', b'{"report": 1}', b"[true]", b"true", b"{}"):
            self.assertFalse(self.ask(no)[0], no)

    def test_a_database_that_does_not_answer_is_closed_after_three_tries(self):
        said, asked = self.ask(OSError(), b"<html>", OSError())
        self.assertEqual((False, 3), (said, len(asked)))
        self.assertTrue(self.ask(OSError(), b'{"report": true}')[0])
        self.assertEqual(("POST", b"{}"), (asked[0].get_method(), asked[0].data))

    def test_the_file_changes_with_the_answer_or_once_a_day(self):
        text = cs.renewed("", True, NOW)
        self.assertEqual({"v": 1, "report": True, "at": "2027-01-04T12:00:00Z"}, json.loads(text))
        self.assertIsNone(cs.renewed(text, True, NOW + datetime.timedelta(hours=19)))
        self.assertIsNotNone(cs.renewed(text, True, NOW + datetime.timedelta(hours=20)))
        self.assertIn("false", cs.renewed(text, False, NOW + datetime.timedelta(hours=1)))
        for strange in ("[]", "x", '{"report": true, "at": 5}', '{"report": true, "at": "2027-01-04T12:00:00"}', '{"report": true, "at": "2999-01-01T00:00:00Z"}'):
            self.assertIsNotNone(cs.renewed(strange, True, NOW), strange)


if __name__ == "__main__":
    unittest.main()
