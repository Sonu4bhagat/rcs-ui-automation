# Report inputs

The Excel test report attached to the Jenkins email (`utils.ReleaseReportWorkbook`) reads these files.
They are optional: when a file has no data rows, its sheet shows "Input not provided".
Lines starting with `#` are ignored. Keep the header line as it is.

| File | Used by | Keep up to date |
|---|---|---|
| `requirement_mapping.csv` | Sheet 2 - Requirement Traceability Matrix | When requirements or tests change |
| `defects.csv` | Sheet 5 - Defect Summary, sheet 4 (Linked defect), sheet 8 (open defects) | Before each release run |
| `manual_test_counts.csv` | Sheet 6 - Automation Coverage | When the manual test suite changes |

## Report types

- **Execution** (default, every run): sheets 1 Execution Summary, 3 Test Case Details, 4 Failed Test Analysis.
- **Release** (Jenkins `REPORT_TYPE = Release`): all 8 sheets, adding 2 Traceability, 5 Defects, 6 Coverage,
  7 Stability and 8 Release Sign-off.
- **Custom** (Jenkins `REPORT_TYPE = Custom`): only the reports ticked in the `REPORT_1_...` to `REPORT_8_...` boxes.
- **None** (Jenkins `REPORT_TYPE = None`): no Excel report; the email and Extent report are sent as usual.

## Settings (config.properties, or -D / environment variable)

| Key | Meaning |
|---|---|
| `report.type` | `Execution`, `Release`, `Custom` or `None` |
| `report.sheets` | For `Custom`: sheet numbers, e.g. `1,4,8` |
| `release.version` | Shown on the sheets and in the email subject |
| `report.input.dir` | Folder of these files |
| `report.history.file` | Run history used by sheet 7 (Jenkins builds only) |
| `report.stability.runs` | How many recent runs sheet 7 covers |
| `report.exit.min.pass.rate` | Sign-off target: minimum pass rate in % (empty = not set) |
| `report.exit.max.open.critical` | Sign-off target: maximum open Blocker / Critical defects (empty = not set) |

Do not put credentials or personal data (such as customer phone numbers) in these files.
