import unittest
from trip_build import select


def run(identifier, status="completed", code="27"):
    return dict(id=identifier, display_title=f"TripCanvas build v{code}", status=status,
                conclusion="success", html_url=f"run/{identifier}", head_sha="frozen",
                event="workflow_dispatch", head_branch="main", path=".github/workflows/play-internal.yml")


class TripCanvasBuilder(unittest.TestCase):
    def choose(self, rows, current=None, digest=lambda _: "abc"):
        return select(rows, "owner/repo", "frozen", "27", current,
                      lambda repo, sha, code, identifier: dict(aab_sha256=digest(identifier)))

    def test_second_request_reuses_only_matching_release(self):
        builds = []
        for _ in range(2):
            if not self.choose(builds + [run(90, code="28")]):
                builds.append(run(10))
        self.assertEqual(len(builds), 1)

    def test_active_and_queued(self):
        with self.assertRaisesRegex(RuntimeError, "run/10"):
            self.choose([run(10, "in_progress")])
        self.assertFalse(self.choose([run(10, "in_progress"), run(20, "pending")], current=10))

    def test_disagreement_blocks_publish(self):
        with self.assertRaisesRegex(RuntimeError, "Conflicting"):
            self.choose([run(10), run(20)], digest=str)
