-- Execute once for databases initialized before the conversation cockpit redesign.
-- Skip this file when docs/sql/add-conversation-chat.sql already created the title column.
-- Flyway is disabled; execute this file manually against an existing database only once.

ALTER TABLE conversation_session
    ADD COLUMN title VARCHAR(80) NOT NULL DEFAULT '新对话' AFTER user_id;

UPDATE conversation_session session
JOIN (
    SELECT conversation_id, MIN(id) AS first_message_id
    FROM conversation_message
    WHERE role = 'USER'
    GROUP BY conversation_id
) first_message ON first_message.conversation_id = session.id
JOIN conversation_message message ON message.id = first_message.first_message_id
SET session.title = CONCAT(
    LEFT(REGEXP_REPLACE(TRIM(message.content), '[[:space:]]+', ' '), 28),
    IF(CHAR_LENGTH(REGEXP_REPLACE(TRIM(message.content), '[[:space:]]+', ' ')) > 28, '…', '')
)
WHERE session.title = '新对话';

ALTER TABLE conversation_message
    DROP CHECK chk_conversation_message_dispatch_status;

ALTER TABLE conversation_message
    ADD CONSTRAINT chk_conversation_message_dispatch_status
        CHECK (dispatch_status IS NULL OR dispatch_status IN
            ('PENDING', 'LEASED', 'COMPLETED', 'CANCELLED'));
