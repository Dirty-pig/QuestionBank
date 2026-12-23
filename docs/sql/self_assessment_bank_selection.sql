-- Preserve the selected banks without changing existing self-assessment snapshots.
SET @self_assessment_bank_selection_ddl = IF(
  EXISTS(SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'et_self_assessment_attempt' AND column_name = 'bank_selection'),
  'DO 0',
  'ALTER TABLE et_self_assessment_attempt ADD COLUMN bank_selection MEDIUMTEXT NULL AFTER bank_name'
);
PREPARE self_assessment_bank_selection FROM @self_assessment_bank_selection_ddl;
EXECUTE self_assessment_bank_selection;
DEALLOCATE PREPARE self_assessment_bank_selection;
