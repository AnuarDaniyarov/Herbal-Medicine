-- Require pgvector on PostgreSQL instead of silently leaving embeddings as TEXT.
CREATE EXTENSION IF NOT EXISTS vector;

DO $$
DECLARE
    embedding_type TEXT;
BEGIN
    SELECT udt_name
    INTO embedding_type
    FROM information_schema.columns
    WHERE table_schema = current_schema()
      AND table_name = 'knowledge_claims'
      AND column_name = 'embedding';

    IF embedding_type IS NULL THEN
        ALTER TABLE knowledge_claims ADD COLUMN embedding vector(384);
    ELSIF embedding_type <> 'vector' THEN
        ALTER TABLE knowledge_claims
            ALTER COLUMN embedding TYPE vector(384)
            USING NULLIF(btrim(embedding::text), '')::vector(384);
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS ix_knowledge_claims_embedding
    ON knowledge_claims USING hnsw (embedding vector_cosine_ops);
