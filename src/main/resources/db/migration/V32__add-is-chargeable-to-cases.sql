ALTER TABLE cases
    ADD COLUMN is_chargeable BOOLEAN NOT NULL DEFAULT TRUE;

COMMENT ON COLUMN cases.is_chargeable IS
    'Whether exporting this case consumes credits. Set explicitly on every export: FALSE while fewer '
    'than billing.refinement.charge-threshold other refinements of the same parent case have been '
    'exported (a reset export does not count), TRUE otherwise. '
    'Accounts whose exports the billing service skips (Enterprise) are invoiced from the chargeable '
    'cases collected over the billing period, so the flag must be persisted even when no credits are taken.';
