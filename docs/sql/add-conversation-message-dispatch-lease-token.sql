-- Execute after docs/sql/add-conversation-message-dispatch-lease.sql.
-- Adds owner fencing to the previously released dispatch lease schema.
-- Flyway is disabled; execute this manual upgrade once in the documented order.

ALTER TABLE conversation_message
    ADD COLUMN dispatch_lease_token VARCHAR(36) NULL AFTER dispatch_status;

-- Leases created before tokens existed have no safe owner identity. Make them recoverable.
UPDATE conversation_message
SET dispatch_status = 'PENDING',
    dispatch_lease_token = NULL,
    dispatch_lease_until = NULL
WHERE dispatch_status = 'LEASED';
