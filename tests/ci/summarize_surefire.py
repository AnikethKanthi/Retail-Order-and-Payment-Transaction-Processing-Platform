"""Write Maven Surefire results to the GitHub Actions job summary."""

import os
import sys
import xml.etree.ElementTree as ET
from pathlib import Path


def main() -> int:
    root = Path(sys.argv[1] if len(sys.argv) > 1 else "backend")
    files = sorted(root.glob("**/target/surefire-reports/TEST-*.xml"))
    totals = {"tests": 0, "failures": 0, "errors": 0, "skipped": 0}
    rows = []
    for path in files:
        try:
            suite = ET.parse(path).getroot()
            counts = {name: int(suite.get(name, "0")) for name in totals}
        except (ET.ParseError, ValueError) as exc:
            rows.append(f"| `{path}` | Invalid XML: {type(exc).__name__} |")
            totals["errors"] += 1
            continue
        for name, count in counts.items():
            totals[name] += count
        result = "failed" if counts["failures"] or counts["errors"] else "passed"
        rows.append(f"| `{suite.get('name', path.stem)}` | {result} |")

    if not files:
        rows.append("| No Surefire XML reports found | Check Maven output |")
    summary = [
        "## Backend JUnit results",
        "",
        f"Tests: {totals['tests']} · Failures: {totals['failures']} · "
        f"Errors: {totals['errors']} · Skipped: {totals['skipped']}",
        "",
        "| Suite | Result |",
        "| --- | --- |",
        *rows,
        "",
        "Full XML and text reports are available in the backend-junit-reports artifact.",
    ]
    output = "\n".join(summary) + "\n"
    if destination := os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(destination, "a", encoding="utf-8") as handle:
            handle.write(output)
    else:
        print(output)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
