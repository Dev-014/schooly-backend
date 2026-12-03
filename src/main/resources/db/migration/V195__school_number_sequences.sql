-- Per-school numbering for admission numbers and staff codes.
-- A row is created with defaults the first time a number is needed; edit it to change the format.
CREATE TABLE IF NOT EXISTS school_number_sequences (
    school_id  bigint      NOT NULL,
    kind       varchar(20) NOT NULL,
    prefix     varchar(30) NOT NULL,
    padding    integer     NOT NULL DEFAULT 4 CHECK (padding BETWEEN 1 AND 9),
    next_value bigint      NOT NULL DEFAULT 1 CHECK (next_value >= 1),
    PRIMARY KEY (school_id, kind),
    CHECK (kind IN ('ADMISSION', 'STAFF'))
);
