#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
./mvnw -B -ntp clean verify
python3 -m unittest discover -s .claude/hooks -p 'test_*.py'
python3 - <<'PY'
import glob
import xml.etree.ElementTree as ET

report = ET.parse("target/site/jacoco/jacoco.xml").getroot()
line = report.find("./counter[@type='LINE']")
if line is None:
    raise SystemExit("JaCoCo line coverage report missing.")
covered, missed = int(line.attrib["covered"]), int(line.attrib["missed"])
if covered + missed == 0 or covered * 100 < (covered + missed) * 90:
    raise SystemExit("Coverage is below 90%.")
tests = sum(int(ET.parse(p).getroot().attrib["tests"])
            for p in glob.glob("target/surefire-reports/TEST-*.xml"))
if not tests:
    raise SystemExit("No unit tests were executed.")
print(f"Quality gate: {tests} Java unit tests, {100 * covered / (covered + missed):.2f}% line coverage.")
PY
