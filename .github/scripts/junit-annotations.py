#!/usr/bin/env python3
"""Prints every failed test in the JUnit reports under a folder as a GitHub annotation.

The run page then shows which test failed and why, without downloading the report.
"""
import pathlib
import sys
import xml.etree.ElementTree as ET

root = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else ".")
count = 0
for report in sorted(root.rglob("*.xml")):
    if "test-results" not in report.as_posix() and "androidTest-results" not in report.as_posix():
        continue
    try:
        tree = ET.parse(report)
    except ET.ParseError:
        continue
    for case in tree.iter("testcase"):
        for problem in list(case.findall("failure")) + list(case.findall("error")):
            name = f"{case.get('classname', '')}.{case.get('name', '')}"
            text = (problem.get("message") or problem.text or "").strip()
            # Annotations are one line; %0A is GitHub's way of keeping the line breaks.
            body = text[:3000].replace("%", "%25").replace("\r", "").replace("\n", "%0A")
            print(f"::error title={name}::{body}")
            count += 1
print(f"{count} failed test(s) in {root}")
