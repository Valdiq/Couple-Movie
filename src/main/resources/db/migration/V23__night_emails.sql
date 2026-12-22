-- R-27: an email to the other members when a movie night is planned, changed or cancelled (on until the user turns
-- it off in Profile), in the language the user last used the app in (null: their push language, else English).
alter table push_preferences add column email_movie_nights boolean not null default true;
alter table push_preferences add column lang varchar(10);
