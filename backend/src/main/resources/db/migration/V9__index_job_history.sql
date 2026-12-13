CREATE INDEX idx_job_customer_history
    ON job (customer_user_id, accepted_at DESC, id DESC);

CREATE INDEX idx_job_professional_history
    ON job (professional_user_id, accepted_at DESC, id DESC);
