ALTER TABLE service_request
    ADD COLUMN duration_minutes INTEGER NOT NULL DEFAULT 60,
    ADD CONSTRAINT service_request_duration_range CHECK (duration_minutes BETWEEN 1 AND 480);
