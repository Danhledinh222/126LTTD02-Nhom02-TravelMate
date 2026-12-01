/* @now is the UTC clock sampled once for this row; both values are datetime2(7). */
CASE WHEN [UpdatedAt] >= @now THEN DATEADD(nanosecond, 100, [UpdatedAt]) ELSE @now END
