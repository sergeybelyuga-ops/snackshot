# :metrics

Anonymous daily product metrics sent through the broker (WBS 10.1, 10.2, §6).

| Class | What |
| --- | --- |
| `RecordingProductMetrics` | Counts recognitions, saves and edits, and samples latency and time-to-log per local day (Room), only while metrics are on. |
| `DailyReportBuilder` | One day as the anonymous report of §6.3: counts, p50/p95 rounded, habit days, `test` flag. The report id is SHA-256 of an on-device secret and the day. |
| `MetricsUploader` | Sends finished days and deletes them once accepted; deletes everything when metrics are off; keeps unsent days for 7 days. |
| `MetricsUploadWorker` | WorkManager, once a day with a network connection, exponential backoff. |
