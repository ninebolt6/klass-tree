import argparse
import os
import shutil
import subprocess
from pathlib import Path
from xml.etree import ElementTree

TEST_TASK = ":klass-tree-gradle-plugin:test"
RESULTS_DIR = Path("klass-tree-gradle-plugin/build/test-results/test")


def discovered_methods():
    methods = set()
    for report in RESULTS_DIR.glob("TEST-*.xml"):
        for case in ElementTree.parse(report).iter("testcase"):
            method = case.attrib["name"]
            if method.endswith(")"):
                method = method.rsplit("(", 1)[0]
            methods.add((case.attrib["classname"], method))
    return sorted(methods)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("shard", type=int)
    parser.add_argument("shard_count", type=int)
    args = parser.parse_args()
    if not 1 <= args.shard <= args.shard_count:
        raise SystemExit(f"Shard must be between 1 and {args.shard_count}")

    subprocess.run(["./gradlew", TEST_TASK, "--test-dry-run"], check=True)
    methods = discovered_methods()
    selected = methods[args.shard - 1 :: args.shard_count]
    if not selected:
        raise SystemExit(f"No plugin tests discovered for shard {args.shard}")

    shutil.rmtree(RESULTS_DIR, ignore_errors=True)
    # TestKit resolves dependencies inside nested builds, so cached test results are not safe to reuse.
    command = ["./gradlew", TEST_TASK, "--rerun", "--stacktrace"]
    for classname, method in selected:
        print(f"Shard {args.shard}: {classname}.{method}", flush=True)
        command.extend(("--tests", f"{classname}.{method}"))
    os.execv(command[0], command)


if __name__ == "__main__":
    main()
