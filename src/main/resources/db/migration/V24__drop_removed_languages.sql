-- German, Italian and Portuguese left the app (PR #122); their film texts were kept but are never read. Removing them
-- gives their space back to the languages in use, which are filled as people open films (OnDemandTranslator).
DELETE FROM movie_translations WHERE language NOT IN ('pl', 'uk', 'es', 'fr');
