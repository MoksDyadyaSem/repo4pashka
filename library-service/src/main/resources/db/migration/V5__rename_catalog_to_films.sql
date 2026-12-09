ALTER TABLE authors RENAME TO directors;
ALTER TABLE books RENAME TO films;
ALTER TABLE films RENAME COLUMN author_id TO director_id;
ALTER TABLE films RENAME COLUMN isbn TO catalog_code;
ALTER TABLE films RENAME COLUMN publication_year TO release_year;
ALTER TABLE films RENAME CONSTRAINT books_pkey TO films_pkey;
ALTER TABLE films RENAME CONSTRAINT books_isbn_key TO films_catalog_code_key;
ALTER TABLE films RENAME CONSTRAINT books_author_id_fkey TO films_director_id_fkey;
ALTER TABLE films RENAME CONSTRAINT chk_books_publication_year TO chk_films_release_year;
ALTER TABLE directors RENAME CONSTRAINT authors_pkey TO directors_pkey;
ALTER INDEX idx_books_author_id RENAME TO idx_films_director_id;

UPDATE films SET status = 'PUBLISHED' WHERE status = 'AVAILABLE';

ALTER TABLE author_idempotency RENAME TO director_idempotency;
ALTER TABLE director_idempotency RENAME COLUMN author_id TO director_id;
ALTER TABLE director_idempotency RENAME CONSTRAINT author_idempotency_pkey TO director_idempotency_pkey;
ALTER INDEX idx_author_idempotency_expiry RENAME TO idx_director_idempotency_expiry;
UPDATE director_idempotency SET operation = 'create-director-v1' WHERE operation = 'create-author-v1';
