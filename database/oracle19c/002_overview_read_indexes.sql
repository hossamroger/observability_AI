-- Execute once as observability schema owner after DBA review. Existing data is preserved.
CREATE INDEX IDX_OBS_METRIC_WINDOW ON OBS_METRIC_SNAPSHOT (IS_DEMO, WINDOW_END_UTC, SOURCE_SYSTEM);
