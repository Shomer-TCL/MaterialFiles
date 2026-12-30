#!/usr/bin/env python3
"""Plan all mandatory emulator groups or retry only failed jobs using exact APKs."""
import argparse, ast, hashlib, json, os, pathlib, re, runpy, subprocess, sys, tempfile
ROOT = pathlib.Path(__file__).resolve().parents[2]
GALLERY = (ROOT / "scripts/flip2-e2e.py").exists()
WORKFLOW = ".github/workflows/android-e2e.yml" if GALLERY else ".github/workflows/e2e.yml"
BUILD = "Build and package exact QA APKs"
PLAN = "Plan mandatory Android 11 groups"
HOST = "Host tests and lint passed"
AGG = "All mandatory Android 11 groups passed"
ARTIFACT = "qa-apks"
SHA = re.compile(r"[0-9a-f]{40}")
HEX = re.compile(r"[0-9a-f]{64}")
# One audited timeout-only fixture repair. All APK-producing inputs remain
# exactly those of the first full run; the changed group must be rerun.
FIXTURE_BASE = "4f5f010d065554471e936c40bdd31281ebc85473"
FIXTURE_RUN = "52408990953"
FIXTURE_GROUP = "large-directories"
FIXTURE_JOB_IDS = {
    PLAN: 162116026618, BUILD: 162116101290,
    "Android 11 / entry-zip": 162118215779,
    "Android 11 / editor": 162118215827,
    "Android 11 / entry-mixed-a": 162118215853,
    "Android 11 / entry-icon": 162118215855,
    "Android 11 / setup": 162118215875,
    "Android 11 / performance": 162118215895,
    "Android 11 / entry-folder": 162118215900,
    "Android 11 / large-directories": 162118215915,
    "Android 11 / entry-mixed-b": 162118215949,
    "Android 11 / picker": 162118216061,
}
FIXTURE_PATHS = {
    ".github/tests/one_copy.py",
    ".github/scripts/qa-plan.py",
    ".github/scripts/test-qa-plan.py",
    ".github/workflows/e2e.yml",
}


# Audited chooser/menu navigation-only corrections for the redesigned file manager.
# The exact compiled APK and the nine already-successful native groups are retained.
PERF_BASE = "007433d7768e44c07105913f1371387a853975d9"
PERF_RUN = "52683740955"
PERF_ARTIFACT = 18212783641
PERF_DIGEST = "sha256:cfdb5b89ca3272514fa1e92eace81d5c34653dc028bf4c4dea6f07ed7631a7b4"
PERF_PATHS = {".github/tests/one_copy.py", ".github/scripts/qa-plan.py", ".github/scripts/test-qa-plan.py"}
PERF_JOBS = {
    PLAN: 163043798940, BUILD: 163043845847, AGG: 163047631744,
    "Android 11 / entry-icon": 163045722098,
    "Android 11 / entry-mixed-a": 163045722108,
    "Android 11 / setup": 163045722126,
    "Android 11 / entry-mixed-b": 163045722133,
    "Android 11 / performance": 163045722135,
    "Android 11 / picker": 163045722150,
    "Android 11 / entry-zip": 163045722164,
    "Android 11 / editor": 163045722194,
    "Android 11 / entry-folder": 163045722196,
    "Android 11 / large-directories": 163045722213,
}


def require(ok, message):
    if not ok:
        raise ValueError(message)


def command(*args):
    return subprocess.check_output(args, text=True).strip()


def inventory():
    if GALLERY:
        source = ast.parse((ROOT / "scripts/flip2-e2e.py").read_text())
        checks = next(n.value for n in source.body if isinstance(n, ast.Assign)
                      and any(isinstance(t, ast.Name) and t.id == "CHECKS" for t in n.targets))
        expected = [n.id for n in checks.elts]
        groups = {
            "short": [],
            "grid": ["grid_and_groups"],
            "theme": ["modern_theme_and_selection", "help_page"],
            "viewer-edit": ["viewer", "crop_on_the_rom", "crop_download_plain", "edit_and_replace"],
            "sharing": ["select_share"],
            "mutations": ["select_trash_restore", "trash_android_prompt", "copy_and_move", "select_all"],
            "video-pickers": ["video", "picking", "viewing"],
        }
        assigned = [case for cases in groups.values() for case in cases]
        require(len(set(assigned)) == len(assigned) and set(assigned) == set(expected),
                "Gallery instrumentation inventory changed")
        return groups, None
    sys.path.insert(0, str(ROOT / ".github/tests"))
    old_argv = sys.argv
    try:
        with tempfile.TemporaryDirectory() as tmp:
            sys.argv = ["one_copy.py", "synthetic-asker.apk", tmp]
            source = runpy.run_path(str(ROOT / ".github/tests/one_copy.py"), run_name="qa_inventory")
    finally:
        sys.argv = old_argv
        sys.path.pop(0)
    ways, orders = list(source["WAYS"]), source["ORDERS"]
    checks = [f.__name__ for f in source["CHECKS"]]
    groups = {
        "setup": [],
        "entry-icon": ways + orders[:5],
        "entry-folder": orders[5:10],
        "entry-zip": orders[10:15],
        "entry-mixed-a": orders[15:22],
        "entry-mixed-b": orders[22:],
        "picker": ["picking_for_another_app", "picker_left_open", "folder_in_another_apps_task", "zip_by_every_name"],
        "editor": ["unsaved_text_is_kept", "second_window"],
        "performance": ["local_search_latest_query", "local_selection_copy_checksum", "local_photo_warm_return", "local_properties_refresh", "shomer_card_geometry_and_themes"],
        "large-directories": ["local_directory_responsiveness", "local_cross_folder_selection"],
    }
    expected = ways + orders + checks
    assigned = [case for cases in groups.values() for case in cases]
    require(len(set(assigned)) == len(assigned) and set(assigned) == set(expected),
            "MaterialFiles native scenario inventory changed")
    return groups, source


def selector(cases, source):
    if source is None:
        return ",".join(cases)
    # Each multi-opening sequence compares its Back history with the equivalent
    # solo opening. Run those original prerequisite solo cases in the same shard.
    baselines = set()
    for case in cases:
        if case in source["ORDERS"]:
            requested = [way for way in case.split() if way in source["SHOWS"]] or ["icon"]
            baselines.add(requested[-1])
    return ",".join(dict.fromkeys([way for way in source["WAYS"] if way in baselines] + list(cases)))


def matrix(groups, source):
    return [{"group": group, "only": selector(cases, source)} for group, cases in groups.items()]


def sha256(path):
    h = hashlib.sha256()
    with path.open("rb") as data:
        for chunk in iter(lambda: data.read(1024*1024), b""):
            h.update(chunk)
    return h.hexdigest()


def pack(commit, app, helper, directory):
    require(SHA.fullmatch(commit), "Invalid source commit")
    directory.mkdir(parents=True, exist_ok=False)
    for name, src in (("app.apk", app), ("helper.apk", helper)):
        require(src.is_file() and src.stat().st_size > 0, f"Missing {name}")
        (directory / name).write_bytes(src.read_bytes())
    manifest = {"source": commit, "files": {name: sha256(directory / name) for name in ("app.apk", "helper.apk")}}
    (directory / "manifest.json").write_text(json.dumps(manifest, sort_keys=True) + "\n")
    verify(commit, directory)


def verify(commit, directory):
    require(SHA.fullmatch(commit), "Invalid exact source")
    require({p.name for p in directory.iterdir()} == {"manifest.json", "app.apk", "helper.apk"}, "Unexpected artifact contents")
    require(all(p.is_file() and not p.is_symlink() for p in directory.iterdir()), "Invalid artifact file")
    manifest = json.loads((directory / "manifest.json").read_text())
    require(set(manifest) == {"source", "files"} and manifest["source"] == commit, "Wrong source manifest")
    require(set(manifest["files"]) == {"app.apk", "helper.apk"}, "Missing APK digests")
    for name, digest in manifest["files"].items():
        apk = directory / name
        require(HEX.fullmatch(digest) and apk.stat().st_size > 0 and sha256(apk) == digest,
                f"APK digest mismatch: {name}")


def prior_retry(run, response, repo, commit, rows):
    require(run.get("head_sha") == commit and run.get("path") == WORKFLOW and
            run.get("event") == "workflow_dispatch" and run.get("run_attempt") == 1 and
            run.get("head_repository", {}).get("full_name", "").lower() == repo.lower() and
            run.get("status") == "completed" and run.get("conclusion") == "failure",
            "Only a completed failed full run of this exact source may be reused")
    jobs = response.get("jobs", [])
    named = {j.get("name"): j.get("conclusion") for j in jobs}
    require(response.get("total_count") == len(jobs) == len(named), "Incomplete or duplicate prior jobs")
    expected = {"Android 11 / " + row["group"] for row in rows}
    actual = {name for name in named if isinstance(name, str) and name.startswith("Android 11 / ")}
    require(actual == expected and all(named[name] in ("success", "failure") for name in expected),
            "Prior run was partial, canceled, skipped, or had a different group inventory")
    require(named.get(PLAN) == "success" and named.get(BUILD) == "success" and named.get(AGG) == "failure",
            "Prior plan/build/full aggregate not verified")
    if GALLERY:
        require(named.get(HOST) == "success", "Prior Gallery host/lint checks failed")
    retry = [row for row in rows if named["Android 11 / " + row["group"]] == "failure"]
    require(retry, "No failed device groups")
    return retry


def fixture_reuse_source(prior, run, commit, parent, changed_paths, retry, jobs):
    require(not GALLERY and prior == FIXTURE_RUN and run.get("head_sha") == FIXTURE_BASE
            and parent == FIXTURE_BASE and commit != FIXTURE_BASE
            and set(changed_paths) == FIXTURE_PATHS
            and any(row["group"] == FIXTURE_GROUP for row in retry),
            "Unapproved test-only change or changed-group success cannot be inherited")
    named = {j.get("name"): j for j in jobs}
    require(all(named.get(name, {}).get("id") == job_id for name, job_id in FIXTURE_JOB_IDS.items())
            and all(j.get("run_id") == int(FIXTURE_RUN)
                    and j.get("head_sha", FIXTURE_BASE) in (None, FIXTURE_BASE)
                    for j in jobs), "Original exact run/job/source evidence does not match")
    return FIXTURE_BASE


def perf_fixture_source(prior, run, commit, parent, changed_paths, retry, jobs):
    require(not GALLERY and prior == PERF_RUN and run.get("head_sha") == PERF_BASE
            and parent == PERF_BASE and commit != PERF_BASE
            and set(changed_paths) == PERF_PATHS
            and [row["group"] for row in retry] == ["performance"],
            "Unapproved performance fixture change or wrong failed group")
    named = {j.get("name"): j for j in jobs}
    require(all(named.get(name, {}).get("id") == job_id for name, job_id in PERF_JOBS.items())
            and all(j.get("run_id") == int(PERF_RUN)
                    and j.get("head_sha", PERF_BASE) in (None, PERF_BASE)
                    for j in jobs), "Original performance run/job/source evidence does not match")
    return PERF_BASE


def plan():
    env = os.environ
    commit, repo, run_id = (env[key] for key in ("GITHUB_SHA", "GITHUB_REPOSITORY", "GITHUB_RUN_ID"))
    require(SHA.fullmatch(commit) and command("git", "rev-parse", "HEAD") == commit and re.fullmatch("[0-9]+", run_id),
            "Wrong checked-out source/run")
    groups, source = inventory()
    rows = matrix(groups, source)
    prior, only = env.get("PRIOR", ""), env.get("ONLY", "")
    require(not (prior and only), "Use either failed-run reuse or selected tests")
    if only:
        require(source is not None, "This workflow does not support selected test names")
        cases = [case.strip() for case in only.split(",") if case.strip()]
        allowed = set(source["WAYS"]) | set(source["ORDERS"]) | {f.__name__ for f in source["CHECKS"]}
        require(cases and set(cases) <= allowed and len(cases) == len(set(cases)), "Unknown/duplicate selected checks")
        rows = [{"group": "selected", "only": selector(cases, source)}]
    apk_source = commit
    if prior:
        require(re.fullmatch("[0-9]+", prior) and prior != run_id, "Invalid prior run")
        run = json.loads(command("gh", "api", f"repos/{repo}/actions/runs/{prior}"))
        jobs = json.loads(command("gh", "api", f"repos/{repo}/actions/runs/{prior}/jobs?per_page=100"))
        require(str(run.get("id")) == prior, "Prior run ID mismatch")
        if run.get("head_sha") == commit:
            rows = prior_retry(run, jobs, repo, commit, rows)
        elif prior == PERF_RUN:
            rows = prior_retry(run, jobs, repo, PERF_BASE, rows)
            apk_source = perf_fixture_source(prior, run, commit,
                command("git", "rev-parse", "HEAD^"),
                command("git", "diff", "--name-only", PERF_BASE, commit).splitlines(), rows, jobs["jobs"])
            original = json.loads(command("gh", "api", f"repos/{repo}/actions/artifacts/{PERF_ARTIFACT}"))
            require(original["id"] == PERF_ARTIFACT and original["name"] == ARTIFACT
                    and not original["expired"] and original["digest"] == PERF_DIGEST
                    and original["workflow_run"]["id"] == int(PERF_RUN)
                    and original["workflow_run"]["head_sha"] == PERF_BASE,
                    "Exact performance APK artifact identity differs")
        else:
            # Exact previous full QA evidence, every changed test rerun. The
            # only allowed cross-SHA reuse is this one direct child commit.
            rows = prior_retry(run, jobs, repo, FIXTURE_BASE, rows)
            parent = command("git", "rev-parse", "HEAD^")
            if parent == "610ffae06d3071e2e7f9413129dea520150efc10":
                require(command("git", "rev-parse", "HEAD^^") == FIXTURE_BASE
                        and set(command("git", "diff", "--name-only", parent, commit).splitlines()) == {
                            ".github/scripts/qa-plan.py", ".github/workflows/e2e.yml",
                            ".github/scripts/__pycache__/qa-plan.cpython-312.pyc",
                            ".github/tests/__pycache__/smoke.cpython-312.pyc"},
                        "Only removal of generated test bytecode and this exact guard is approved")
                parent = FIXTURE_BASE
            apk_source = fixture_reuse_source(
                prior, run, commit, parent,
                command("git", "diff", "--name-only", FIXTURE_BASE, commit).splitlines(), rows, jobs["jobs"])
            original = json.loads(command("gh", "api", f"repos/{repo}/actions/artifacts/18098675074"))
            require(original["id"] == 18098675074 and original["name"] == ARTIFACT
                    and not original["expired"]
                    and original["digest"] == "sha256:4d3e0eca3360345325d1a11744b03cfb5c0d6cbb0bd86d59a46e7215e042e5e9"
                    and original["workflow_run"]["id"] == int(FIXTURE_RUN)
                    and original["workflow_run"]["head_sha"] == FIXTURE_BASE,
                    "Exact original APK artifact identity differs")
        scratch = pathlib.Path(env["RUNNER_TEMP"]) / "prior-apks"
        scratch.mkdir()
        subprocess.run(("gh", "run", "download", prior, "--repo", repo, "--name", ARTIFACT, "--dir", str(scratch)), check=True)
        verify(apk_source, scratch)
        run_id = prior
    with pathlib.Path(env["GITHUB_OUTPUT"]).open("a") as out:
        out.write("matrix=" + json.dumps({"include": rows}, separators=(",", ":")) + "\n")
        out.write("apk_run=" + run_id + "\n")
        out.write("apk_source=" + apk_source + "\n")
    print(json.dumps(rows, indent=2))


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    sub = parser.add_subparsers(dest="cmd", required=True)
    sub.add_parser("plan")
    p = sub.add_parser("package")
    p.add_argument("commit")
    for name in ("app", "helper", "directory"):
        p.add_argument(name, type=pathlib.Path)
    p = sub.add_parser("verify")
    p.add_argument("commit")
    p.add_argument("directory", type=pathlib.Path)
    sub.add_parser("inventory")
    args = parser.parse_args()
    if args.cmd == "plan":
        plan()
    elif args.cmd == "package":
        pack(args.commit, args.app, args.helper, args.directory)
    elif args.cmd == "verify":
        verify(args.commit, args.directory)
    else:
        print(json.dumps(matrix(*inventory()), indent=2))
