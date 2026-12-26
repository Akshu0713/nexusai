-- The [n] used in an answer. A new migration, because earlier ones have already run.
ALTER TABLE message_citations ADD COLUMN number INT NOT NULL DEFAULT 1;
