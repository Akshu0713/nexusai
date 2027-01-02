-- Every document whose text the model saw while writing an answer, cited or not.
-- Null for the user's messages, fixed replies and answers saved before this column existed.
ALTER TABLE chat_messages ADD COLUMN source_documents UUID[];
