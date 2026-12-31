-- Keep historical catalogue rating aggregates separate so user reviews can be
-- merged with the seeded history without destroying the storefront rating.

ALTER TABLE product
    ADD COLUMN seeded_rating NUMERIC(3, 2) NOT NULL DEFAULT 0 CHECK (seeded_rating >= 0 AND seeded_rating <= 5),
    ADD COLUMN seeded_review_count INT NOT NULL DEFAULT 0 CHECK (seeded_review_count >= 0);

UPDATE product SET seeded_rating = rating, seeded_review_count = review_count;
