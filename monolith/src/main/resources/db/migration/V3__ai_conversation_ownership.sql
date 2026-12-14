ALTER TABLE ai_conversations ADD COLUMN IF NOT EXISTS clerk_user_id VARCHAR(128);
CREATE INDEX IF NOT EXISTS idx_ai_conversations_clerk_user_id ON ai_conversations (clerk_user_id);
