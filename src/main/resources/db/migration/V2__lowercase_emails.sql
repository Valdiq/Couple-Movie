-- IMP-03 (D-22): emails are compared lower-case. Lower-case existing rows unless that would collide
-- with another account that differs only by case; those rows are left as they are (the app still finds
-- them by exact match) and need a manual merge.
UPDATE users u
SET email = lower(trim(u.email))
WHERE u.email <> lower(trim(u.email))
  AND NOT EXISTS (SELECT 1 FROM users o WHERE o.id <> u.id AND lower(trim(o.email)) = lower(trim(u.email)));

UPDATE couple_requests
SET receiver_email = lower(trim(receiver_email))
WHERE receiver_email <> lower(trim(receiver_email))
  AND EXISTS (SELECT 1 FROM users u WHERE u.email = lower(trim(couple_requests.receiver_email)));
