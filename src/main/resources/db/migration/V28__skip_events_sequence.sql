-- "Another one" in Surprise Me, a left swipe and "Not for me" failed on production with a primary key conflict: the
-- rows of skip_events were copied from staging, but its id counter (bigserial, not an identity column like the other
-- tables) stayed at the start, so new rows got ids that were already taken. Moves the counter past the highest id and
-- never back; where it is already ahead (staging, a new database) nothing changes.
select setval('skip_events_id_seq', greatest(
    (select coalesce(max(id), 0) + 1 from skip_events),
    (select case when is_called then last_value + 1 else last_value end from skip_events_id_seq)), false);
