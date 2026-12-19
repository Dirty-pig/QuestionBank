-- Allow unknown join dates without changing existing dates or the default for new records.
-- Remove the automatic update so profile changes do not reset the join date.
ALTER TABLE et_user
    MODIFY COLUMN add_date TIMESTAMP NULL DEFAULT CURRENT_TIMESTAMP,
    ALGORITHM=INPLACE,
    LOCK=NONE;
