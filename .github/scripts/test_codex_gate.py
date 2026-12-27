import json
import unittest

from codex_gate import evaluate


class ReviewGateTest(unittest.TestCase):
    def setUp(self):
        self.review = dict(commit_sha="head", status="completed",
                           has_any_findings=False, has_unresolved_findings=False)
        self.security = dict.fromkeys(self.review)

    def summary(self):
        state = json.dumps(dict(code_review=self.review, security_review=self.security))
        bot = {"databaseId": 199175422}
        return dict(author=bot, editor=bot, lastEditedAt="2026-12-27T00:00:00Z",
                    body="<!-- codex-pull-request-review-summary -->\n"
                         f"<!-- codex-review-state:v1 {state} -->\n<details>")

    def test_current_clean_review(self):
        self.assertEqual(evaluate([self.summary()], "head")[0], "success")

    def test_missing_duplicate_stale_or_untrusted(self):
        comment = self.summary()
        for comments in ([], [comment, comment], [dict(comment, author=None)],
                         [dict(comment, editor={"databaseId": 1})],
                         [dict(comment, body=comment["body"].replace("v1", "v2"))]):
            self.assertNotEqual(evaluate(comments, "head")[0], "success")
        self.assertEqual(evaluate([comment], "new")[0], "pending")

    def test_incomplete_or_unclean(self):
        for key, value in (("status", "running"), ("has_any_findings", True),
                           ("has_unresolved_findings", True), ("has_any_findings", None)):
            with self.subTest(key=key, value=value):
                original = self.review[key]
                self.review[key] = value
                self.assertNotEqual(evaluate([self.summary()], "head")[0], "success")
                self.review[key] = original

    def test_active_security_review_must_also_pass(self):
        self.security = dict(self.review, status="running")
        self.assertNotEqual(evaluate([self.summary()], "head")[0], "success")
        self.security = self.review.copy()
        self.assertEqual(evaluate([self.summary()], "head")[0], "success")
