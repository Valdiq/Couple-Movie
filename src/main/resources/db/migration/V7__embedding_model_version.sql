-- Phase 3 item 5: every vector records the model that produced it in metadata.embedding_model (vectors from the
-- old all-MiniLM-L6-v2 model have none). Searches read only current-model vectors and the resumable re-embed looks up
-- "does this film have a current-model vector" per film; this index serves both lookups.
-- Index only: compatible with the previous release.
create index if not exists vector_store_imdb_model_idx
    on vector_store ((metadata ->> 'imdb_id'), (metadata ->> 'embedding_model'));
