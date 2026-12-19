-- Realistic rows for the pre-Flyway schema, including the messes V2, V4 and V8 clean up.
insert into users (id, email, first_name, last_name, username, password, role, is_verified, subscription_plan,
                   partner_id, google_id, created_date, ai_search_prompts_today, avatar_url) values
  (1, 'Anna@Example.com', 'Анна', 'Kowalská', 'anna', '$2a$10$fakehashfakehashfakehashfakehashfakehashfakehashfake', 'USER', true, 'PRO', 2, null, '2026-04-01 10:00:00', 3, 'https://example.com/a.png'),
  (2, 'bob@example.com', 'Bob', 'Žák', 'bob', '$2a$10$fakehashfakehashfakehashfakehashfakehashfakehashfake', 'USER', true, 'FREE', 1, null, '2026-04-02 10:00:00', 0, null),
  -- one-sided link to 2 (V4 clears it), self link (V4 clears it)
  (3, 'carol@example.com', 'Carol', null, 'carol', null, 'USER', false, null, 2, 'g-123', '2026-04-03 10:00:00', null, null),
  (4, 'dan@example.com', 'Dan', null, null, '$2a$10$fakehashfakehashfakehashfakehashfakehashfakehashfake', 'ADMIN', true, 'FREE', 4, null, null, null, null),
  -- differ only by case: V2 must keep both untouched
  (5, 'Dup@Example.com', null, null, null, null, 'USER', true, 'FREE', null, null, null, null, null),
  (6, 'dup@example.com', null, null, null, null, 'USER', true, 'FREE', null, null, null, null, null);
select setval(pg_get_serial_sequence('users', 'id'), 6);

insert into movies (imdb_id, title, genre, imdb_votes, year_val, awards, plot, actors, director, imdb_rating) values
  ('tt0211915', 'Amélie', 'Comedy, Romance', '800,000', '2001', 'Won 1 BAFTA', 'Paris, café', 'Audrey Tautou', 'Jean-Pierre Jeunet', 8.3),
  ('tt0118694', '花樣年華', 'Drama, Romance', '170,000', '2000', 'Nominated', null, null, '王家衛', 8.1),
  ('tt0405159', 'Ирония судьбы', 'Comedy', 'N/A', '1976–', null, null, null, null, null),
  ('tt9999999', 'Odd', 'N/A', 'N/A', '199x', null, null, null, null, null);

insert into user_favorites (user_id, imdb_id, title, genre, poster, year_val, watch_status, user_rating, created_at) values
  (1, 'tt0211915', 'Amélie', 'Comedy, Romance', 'https://example.com/p.jpg', '2001', 'WATCHED', 9.5, '2026-05-01 12:00:00'),
  (2, 'tt0118694', '花樣年華', 'Drama', null, '2000', 'PLAN_TO_WATCH', null, null);

insert into couple_movies (couple_key, imdb_id, title, user1_id, user2_id, user1_rating, user2_rating, watch_status,
                           added_by_user_id, partner_added, user_you_added, poster, created_at) values
  ('1_2', 'tt0211915', 'Amélie', 1, 2, 9, 7.5, 'WATCHLIST', 1, false, true, 'https://example.com/' || repeat('x', 900), '2026-05-02 12:00:00');

insert into couple_requests (sender_id, receiver_email, status, created_at) values
  (3, 'Bob@Example.com', 'BROKEN', '2026-05-03 12:00:00'),
  (5, 'Nobody@Example.com', 'PENDING', null);

insert into auth_tokens (user_id, token, type, expires_at, created_at) values
  (3, 'verify-token-1', 'VERIFY_EMAIL', '2026-06-01 00:00:00', '2026-05-01 00:00:00'),
  (1, 'reset-token-1', 'RESET_PASSWORD', '2026-06-01 00:00:00', null);

insert into emotion_genre_maps (id, emotion) values ('happy', 'Happy'), ('sad', 'Sad');
insert into emotion_genres (emotion_genre_map_id, genre) values ('happy', 'Comedy'), ('happy', 'Animation'), ('sad', 'Drama');

insert into watch_groups (id, owner_id, group_key, name, created_at) values
  (1, 1, 'grp-1', 'Kino Středa', '2026-05-04 12:00:00'), (2, 2, 'grp-2', 'Friday', null);
select setval(pg_get_serial_sequence('watch_groups', 'id'), 2);
-- user 1 in two groups: V4 keeps the oldest membership only
insert into watch_group_members (id, group_id, user_id, joined_at) values
  (1, 1, 1, '2026-05-04 12:00:00'), (2, 2, 1, '2026-05-05 12:00:00'), (3, 2, 2, null);
select setval(pg_get_serial_sequence('watch_group_members', 'id'), 3);
insert into watch_group_movies (id, group_id, imdb_id, title, added_by_user_id, watch_status) values
  (1, 1, 'tt0118694', '花樣年華', 1, 'WATCHLIST');
insert into watch_group_movie_ratings (group_movie_id, user_id, rating, wants_to_watch) values (1, 1, 8, true);
insert into watch_group_requests (group_id, user_id, status, invited_by_owner, created_at) values
  (1, 2, 'PENDING', true, null), (2, 3, 'REJECTED', false, '2026-05-06 12:00:00');

insert into vector_store (id, content, metadata, embedding) values
  ('11111111-1111-1111-1111-111111111111', 'Amélie (2001)', '{"imdb_id": "tt0211915"}',
   array_fill(0.25::real, array[384])::vector),
  ('22222222-2222-2222-2222-222222222222', '花樣年華 (2000)', '{"imdb_id": "tt0118694", "title": "花樣年華"}',
   (select array_agg(((i % 7) - 3) / 10.0)::real[] from generate_series(1, 384) i)::vector);
