-- The answer a draft was shown under, so the chat history can restore it. Older drafts have none.
ALTER TABLE pending_actions ADD COLUMN message_id UUID REFERENCES chat_messages ON DELETE CASCADE;
CREATE INDEX ix_actions_message ON pending_actions (message_id);
