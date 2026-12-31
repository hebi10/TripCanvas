from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from build_duplicate import REPO, previous_build


class BuildDuplicateTests(unittest.TestCase):
    def setUp(self):
        self.run = dict(id=12, event="workflow_dispatch", head_branch="main", head_sha="a"*40,
                        path=".github/workflows/play-internal.yml", status="completed",
                        conclusion="success", head_repository={"full_name": REPO})
        self.file = dict(name="tripcanvas-signed-release-27", expired=False, size_in_bytes=123)

    def fetch(self, path, field):
        return [self.run if field == "workflow_runs" else self.file]

    def test_identical_and_current(self):
        self.assertEqual(previous_build("a"*40, "27", 13, self.fetch), 12)
        self.assertIsNone(previous_build("a"*40, "27", 12, self.fetch))

    def test_changed_version_commit_or_file(self):
        self.assertIsNone(previous_build("a"*40, "28", 13, self.fetch))
        self.assertIsNone(previous_build("b"*40, "27", 13, self.fetch))
        self.file["expired"] = True
        self.assertIsNone(previous_build("a"*40, "27", 13, self.fetch))

    def test_failed_or_external_run_is_not_a_candidate(self):
        for update in (dict(conclusion="failure"), dict(head_repository={"full_name":"other/repo"}),
                       dict(head_branch="dev"), dict(event="pull_request")):
            with self.subTest(update=update):
                original = self.run
                self.run = {**original, **update}
                self.assertIsNone(previous_build("a"*40, "27", 13, self.fetch))
                self.run = original

    def test_invalid_version(self):
        with self.assertRaises(ValueError):
            previous_build("a"*40, "0", 13, self.fetch)
