-- A committed revision changes all public review pages and the rating summary atomically.
-- Old Redis keys expire naturally, without KEYS/SCAN or a growing list of invalidation tasks.
CREATE TABLE public_cache_revision (
 cache_key VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
 revision BIGINT NOT NULL DEFAULT 1,
 CHECK(revision > 0)
) ENGINE=InnoDB;
INSERT INTO public_cache_revision(cache_key,revision) VALUES('petlife:public:reviews',1);
