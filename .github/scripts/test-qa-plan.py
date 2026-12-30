import copy
import importlib.util
import pathlib
import tempfile
import unittest

spec = importlib.util.spec_from_file_location("qa", pathlib.Path(__file__).with_name("qa-plan.py"))
qa = importlib.util.module_from_spec(spec)
spec.loader.exec_module(qa)
SHA = "a"*40
REPO = "Shomer-TCL/G9" if qa.GALLERY else "Shomer-TCL/MaterialFiles"


class QaPlanTest(unittest.TestCase):
    def setUp(self):
        self.groups, self.source = qa.inventory()
        self.rows = qa.matrix(self.groups, self.source)

    def test_inventory_and_baseline_dependencies(self):
        self.assertEqual(len(self.rows), 7 if qa.GALLERY else 10)
        self.assertEqual(len({r["group"] for r in self.rows}), len(self.rows))
        if not qa.GALLERY:
            for row in self.rows:
                cases = row["only"].split(",")
                for case in cases:
                    if case in self.source["ORDERS"]:
                        requested = [way for way in case.split() if way in self.source["SHOWS"]] or ["icon"]
                        self.assertIn(requested[-1], cases)

    def test_prior_full_failed_groups_only(self):
        run = {"head_sha": SHA, "path": qa.WORKFLOW, "event": "workflow_dispatch", "run_attempt": 1,
               "head_repository": {"full_name": REPO}, "status": "completed", "conclusion": "failure"}
        jobs = [{"name": qa.PLAN, "conclusion": "success"}, {"name": qa.BUILD, "conclusion": "success"},
                {"name": qa.AGG, "conclusion": "failure"}]
        if qa.GALLERY:
            jobs.append({"name": qa.HOST, "conclusion": "success"})
        jobs += [{"name": "Android 11 / "+row["group"], "conclusion": "failure" if i == 1 else "success"}
                 for i, row in enumerate(self.rows)]
        response = {"total_count": len(jobs), "jobs": jobs}
        self.assertEqual(qa.prior_retry(run, response, REPO, SHA, self.rows), [self.rows[1]])
        for bad in (dict(run, head_sha="b"*40), dict(run, run_attempt=2), dict(run, conclusion="success")):
            with self.assertRaises(ValueError):
                qa.prior_retry(bad, response, REPO, SHA, self.rows)
        bad = copy.deepcopy(response)
        bad["jobs"][-1]["conclusion"] = "skipped"
        with self.assertRaises(ValueError):
            qa.prior_retry(run, bad, REPO, SHA, self.rows)
        bad = copy.deepcopy(response)
        bad["jobs"].pop()
        with self.assertRaises(ValueError):
            qa.prior_retry(run, bad, REPO, SHA, self.rows)

    def test_fixture_timeout_reuse_scope(self):
        if qa.GALLERY:
            self.skipTest("Material Files fixture")
        run = {"head_sha": qa.FIXTURE_BASE}
        retry = [{"group": qa.FIXTURE_GROUP}]
        paths = list(qa.FIXTURE_PATHS)
        jobs = [{"name": name, "id": job_id, "run_id": int(qa.FIXTURE_RUN),
                 "head_sha": qa.FIXTURE_BASE} for name, job_id in qa.FIXTURE_JOB_IDS.items()]
        self.assertEqual(qa.fixture_reuse_source(qa.FIXTURE_RUN, run, SHA, qa.FIXTURE_BASE, paths, retry, jobs),
                         qa.FIXTURE_BASE)
        for bad in (
            ("999", run, SHA, qa.FIXTURE_BASE, paths, retry),
            (qa.FIXTURE_RUN, {"head_sha": SHA}, SHA, qa.FIXTURE_BASE, paths, retry),
            (qa.FIXTURE_RUN, run, SHA, SHA, paths, retry),
            (qa.FIXTURE_RUN, run, SHA, qa.FIXTURE_BASE, paths + ["app/build.gradle"], retry),
            (qa.FIXTURE_RUN, run, SHA, qa.FIXTURE_BASE, paths[:-1], retry),
            (qa.FIXTURE_RUN, run, SHA, qa.FIXTURE_BASE, paths, [{"group": "editor"}]),
        ):
            with self.assertRaises(ValueError):
                qa.fixture_reuse_source(*bad, jobs)
        wrong = copy.deepcopy(jobs)
        wrong[0]["id"] = 1
        with self.assertRaises(ValueError):
            qa.fixture_reuse_source(qa.FIXTURE_RUN, run, SHA, qa.FIXTURE_BASE, paths, retry, wrong)

    def test_performance_fixture_reuse_exact_scope(self):
        if qa.GALLERY:
            self.skipTest("Material Files fixture")
        jobs = [{"name": name, "id": job_id, "run_id": int(qa.PERF_RUN),
                 "head_sha": qa.PERF_BASE} for name, job_id in qa.PERF_JOBS.items()]
        args = [qa.PERF_RUN, {"head_sha": qa.PERF_BASE}, SHA, qa.PERF_BASE,
                list(qa.PERF_PATHS), [{"group": "performance"}], jobs]
        self.assertEqual(qa.perf_fixture_source(*args), qa.PERF_BASE)
        for index, invalid in ((0, "123"), (3, SHA), (4, list(qa.PERF_PATHS) + ["app/build.gradle"]),
                               (5, [{"group": "editor"}]), (6, jobs[:-1])):
            modified = args.copy(); modified[index] = invalid
            with self.assertRaises(ValueError):
                qa.perf_fixture_source(*modified)

    def test_artifact_exact_both_digests_and_source(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=pathlib.Path(tmp);app=root/"app";helper=root/"helper";artifact=root/"artifact"
            app.write_bytes(b"synthetic app")
            helper.write_bytes(b"synthetic helper")
            qa.pack(SHA,app,helper,artifact)
            qa.verify(SHA,artifact)
            with self.assertRaises(ValueError):
                qa.verify("b"*40,artifact)
            (artifact/"helper.apk").write_bytes(b"changed helper")
            with self.assertRaises(ValueError):
                qa.verify(SHA,artifact)


if __name__ == "__main__":
    unittest.main()
