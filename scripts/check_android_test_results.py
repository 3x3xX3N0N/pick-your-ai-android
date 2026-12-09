#!/usr/bin/env python3
"""Require Gradle JUnit XML results to show executed tests with no failure, error or skip (#59).

A lane passes only if every named results directory holds at least one TEST-*.xml
suite, every suite and case is consistent and outcome-free, and every required test
class actually executed. A missing directory, an empty run or a skipped case fails
the lane instead of reading as green. An optional JSON summary is written for the
retained CI artifact.
"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import sys
import xml.etree.ElementTree as ElementTree

BAD_OUTCOMES = ("failure", "error", "skipped")


class ResultError(Exception):
    pass


def read_suite(path: Path) -> dict:
    if path.is_symlink() or not path.is_file():
        raise ResultError(f"{path}: result must be a regular file")
    try:
        suite = ElementTree.parse(path).getroot()
    except ElementTree.ParseError as error:
        raise ResultError(f"{path}: unreadable JUnit XML ({error})") from None
    if suite.tag != "testsuite" or not suite.attrib.get("name"):
        raise ResultError(f"{path}: not a named JUnit testsuite")
    name = suite.attrib["name"]
    cases = suite.findall("testcase")
    try:
        declared = {key: int(suite.attrib.get(key, "0")) for key in ("tests", "failures", "errors", "skipped")}
    except ValueError:
        raise ResultError(f"{path}: non-numeric suite counters") from None
    if declared["tests"] != len(cases):
        raise ResultError(f"{name}: declares {declared['tests']} tests but records {len(cases)}")
    if not cases:
        raise ResultError(f"{name}: suite executed no tests")
    if any(declared[key] for key in ("failures", "errors", "skipped")):
        raise ResultError(f"{name}: suite reports failures, errors or skips")
    methods = []
    for case in cases:
        method = case.attrib.get("name", "")
        if case.attrib.get("classname") != name or not method:
            raise ResultError(f"{name}: case '{method}' does not belong to its suite")
        outcome = next((tag for tag in BAD_OUTCOMES if case.find(tag) is not None), None)
        if outcome:
            raise ResultError(f"{name}.{method}: {outcome}")
        methods.append(method)
    if len(methods) != len(set(methods)):
        raise ResultError(f"{name}: duplicated test case names")
    return {"class": name, "tests": len(methods)}


def check_results(directories: list[Path], required_classes: list[str]) -> dict:
    lanes, executed = [], {}
    for directory in directories:
        if not directory.is_dir():
            raise ResultError(f"{directory}: results directory is missing")
        files = sorted(directory.glob("TEST-*.xml"))
        if not files:
            raise ResultError(f"{directory}: no JUnit results")
        suites = [read_suite(path) for path in files]
        for suite in suites:
            if suite["class"] in executed:
                raise ResultError(f"{suite['class']}: suite reported more than once")
            executed[suite["class"]] = suite["tests"]
        lanes.append({"directory": directory.as_posix(), "suites": len(suites),
                      "tests": sum(suite["tests"] for suite in suites)})
    missing = sorted(set(required_classes) - set(executed))
    if missing:
        raise ResultError(f"required test classes did not execute: {', '.join(missing)}")
    return {
        "schema": "pyai-android-ci-test-results/v1",
        "result": "passed",
        "tests": sum(executed.values()),
        "suites": len(executed),
        "lanes": lanes,
        "required_classes": sorted(set(required_classes)),
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--results", type=Path, action="append", required=True)
    parser.add_argument("--require-class", action="append", default=[])
    parser.add_argument("--summary", type=Path)
    args = parser.parse_args(argv)
    try:
        summary = check_results(args.results, args.require_class)
    except ResultError as error:
        print(f"Test result failure: {error}", file=sys.stderr)
        return 1
    if args.summary:
        args.summary.parent.mkdir(parents=True, exist_ok=True)
        args.summary.write_text(json.dumps(summary, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    print(f"Verified {summary['tests']} executed tests in {summary['suites']} suites "
          f"({len(summary['required_classes'])} required classes) without failures, errors or skips")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
