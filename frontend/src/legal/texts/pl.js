// Teksty prawne po polsku. The English source is en.js; wording rules are in locales/README.md.
export default {
    privacy: (v) => `
## Kim jesteśmy

CoupleMovie („my”) to aplikacja internetowa, która pomaga parom i małym grupom wspólnie wybierać filmy i seriale.
Prowadzi ją osoba prywatna, a nie firma. To ona decyduje, jak używane są twoje dane (w RODO nazywa się to
„administrator”). W każdej sprawie dotyczącej danych napisz na ${v.contact}.

## Jakie dane zbieramy i po co

**Twoje konto.** Adres e-mail, nazwa użytkownika, imię i nazwisko, hasło (przechowujemy tylko jego nieodwracalny skrót),
zdjęcie profilowe, język, plan i daty okresu próbnego, liczniki limitów planu. Jeśli logujesz się przez Google, także
identyfikator konta Google, imię i nazwisko, e-mail i adres zdjęcia. *Po co:* żeby twoje konto działało (umowa,
art. 6 ust. 1 lit. b RODO).

**Co robisz w aplikacji.** Ulubione, oceny i oznaczenia obejrzanych filmów, połączenie z drugą osobą i wspólna lista,
grupy, ich listy i zaproszenia, tajne oceny z krótkimi notatkami, głosowania w grupie, wieczory filmowe ze strefą
czasową i odpowiedziami, sesje swipe na żywo i same wybory, pominięte filmy, historia zaimportowana z Letterboxd lub
IMDb, twój kraj i serwisy streamingowe, dopasowanie gustów oraz rozmowy na czacie AI. *Po co:* bez tego te funkcje nie
działają (umowa).

**Co widzi druga osoba i grupa.** Osoby, z którymi masz połączenie, widzą tylko to, co pokazuje dana funkcja: wspólne
listy, odkryte oceny, głosy, wieczory filmowe i dopasowanie gustów. Nigdy nie widzą twojego hasła, e-maila ani prywatnych
rozmów z AI.

**Zaproszeni goście.** Gość, który dołącza do swipe na żywo z twojego linku, podaje tylko wyświetlaną nazwę. Jego wybory
należą do tej sesji i znikają razem z nią.

**Powiadomienia push.** Tylko jeśli zezwolisz na nie w przeglądarce. Przechowujemy adres push i klucze przeglądarki,
twój język i ustawienia powiadomień (zgoda, art. 6 ust. 1 lit. a; możesz je wyłączyć w każdej chwili na stronie Profil).

**Bezpieczeństwo i ochrona przed nadużyciami.** Twój adres IP trzymamy tylko w pamięci, żeby ograniczać liczbę zapytań,
a serwery prowadzą dzienniki techniczne (czas, ścieżka, status, błędy). *Po co:* żeby usługa była bezpieczna (prawnie
uzasadniony interes, art. 6 ust. 1 lit. f).

**Jak używana jest aplikacja.** Gdy korzystasz z aplikacji po zalogowaniu, zapisujemy w naszej własnej bazie, w które dni
ją otwierasz (i czy masz wtedy połączenie z drugą osobą), które darmowe limity się kończą, czy zaglądasz do cennika i o
który płatny plan prosisz. Nie zaglądamy w tym celu do twoich rozmów, list ani ocen. *Po co:* żeby wiedzieć, czy aplikacja
jest przydatna i jakie płatne plany zaproponować (prawnie uzasadniony interes, art. 6 ust. 1 lit. f). W każdej chwili możesz
się temu sprzeciwić: napisz do nas.

**Zainteresowanie płatnymi planami.** Jeśli o to poprosisz, napiszemy do ciebie, gdy ruszą płatne plany, i nie użyjemy
twojego adresu w tej sprawie do niczego innego (zgoda, art. 6 ust. 1 lit. a; wycofasz ją w tym samym oknie albo pisząc do
nas). Jeśli napiszesz, co chcesz zobaczyć w planie, przeczytamy to, żeby go ulepszyć (prawnie uzasadniony interes).

**Płatności (jeszcze nie działają).** Gdy ruszą płatne plany, dane płatnicze będzie przetwarzać Stripe. My zachowamy
tylko identyfikatory klienta i subskrypcji w Stripe oraz twój plan. Numeru karty nigdy nie widzimy.

Nie sprzedajemy twoich danych, nie wyświetlamy reklam i nie używamy zewnętrznych narzędzi analitycznych
ani śledzących.

## Funkcje AI i miejsce ich działania

Czat AI i wyszukiwanie AI wysyłają twoją wiadomość i kontekst potrzebny do odpowiedzi (na przykład twoje listy, oceny
i wspólne gusta pary lub grupy) do Google Vertex AI (Gemini) w **multiregionie UE**. Wyszukiwanie AI zamienia też
zapytanie na wektor na naszym serwerze. Te dane służą tylko do przygotowania odpowiedzi i nie używamy ich do niczego
innego. Zgodnie z warunkami Google Cloud firma Google nie trenuje na nich swoich modeli AI
([jak Vertex AI obchodzi się z danymi](https://cloud.google.com/vertex-ai/generative-ai/docs/data-governance)).
Odpowiedzi AI mogą być błędne: więcej w Regulaminie.

## Gdzie przechowujemy twoje dane

- Nasz serwer: Google Cloud Run w regionie **europe-central2 (Warszawa, Polska)**.
- Nasza baza danych: **Neon** Postgres na serwerach w **Unii Europejskiej**.
- AI: **Google Vertex AI**, multiregion UE.
- Sama strona: **Cloudflare Pages**, sieć działająca na całym świecie. Gdy dostarcza stronę, widzi twój adres IP i dane przeglądarki.

## Kto przetwarza dane dla nas

- **Google Cloud** (Google Ireland / Google LLC): hosting, dzienniki, AI (Vertex AI) i logowanie przez Google, jeśli z niego korzystasz.
- **Neon, Inc.**: hosting bazy danych.
- **Cloudflare, Inc.**: hosting i dostarczanie strony.
- **Wysyłka e-maili**: **Google** (Gmail SMTP) wysyła wiadomości o rejestracji, zmianie hasła i zaproszeniach.
- **Usługi push przeglądarek** (Google, Mozilla, Apple lub Microsoft, zależnie od przeglądarki) dostarczają zaszyfrowane powiadomienia.
- **Stripe** (później, gdy ruszą płatności): płatności i faktury.

Dane o filmach pochodzą z **TMDB** (dane o streamingu dostarcza **JustWatch** przez TMDB) i **OMDb**. Wysyłamy im
identyfikatory filmów, a przy niektórych wyszukiwaniach także tekst zapytania, ale nigdy dane twojego konta.

Te firmy przetwarzają twoje dane na podstawie swoich warunków przetwarzania danych. Część z nich działa w USA. Gdy dane
opuszczają UE, podstawą ich przekazania są Ramy ochrony danych UE-USA (Data Privacy Framework) albo standardowe klauzule
umowne UE.

## Jak długo je przechowujemy

- Konto i dane w aplikacji: do usunięcia konta. Usunięcie działa od razu.
- Podgląd importowanej historii: 24 godziny. Pominięte filmy: 180 dni.
- Dane o korzystaniu z aplikacji: 180 dni. Plany, o które prosisz, i twoje odpowiedzi: do usunięcia konta.
- Sesje swipe na żywo: 30 dni od zakończenia. Dostęp gościa: 24 godziny. Linki z zaproszeniem: 7 dni.
- Linki do logowania i zmiany hasła: do czasu ich wygaśnięcia.
- Dzienniki serwera: 30 dni (domyślny okres Google Cloud Logging).
- Kopie zapasowe bazy: usunięte dane mogą pozostać w kopiach do 30 dni, a potem znikają na dobre.
- Dane o płatnościach (później): tak długo, jak wymagają tego przepisy podatkowe.

## Twoje prawa

Zgodnie z RODO możesz uzyskać dostęp do swoich danych, poprawić je, wyeksportować i usunąć, ograniczyć ich użycie lub
wnieść wobec niego sprzeciw, a także w każdej chwili wycofać zgodę. Dwie rzeczy zrobisz bez naszej pomocy na stronie
**Profil**, w części **Twoje dane**:

- **Pobierz moje dane**: plik JSON ze wszystkim, co przechowujemy o twoim koncie.
- **Usuń moje konto**: od razu usuwa konto i jego dane. Grupa, którą prowadzisz, zostanie zamknięta, połączenie z drugą
  osobą zniknie, a razem z nim wspólna lista, wieczory filmowe i tajne oceny pary.

W każdej innej sprawie napisz na ${v.contact}. Odpowiadamy w ciągu miesiąca. Możesz też złożyć skargę do organu ochrony
danych w kraju UE, w którym mieszkasz, pracujesz lub w którym twoim zdaniem doszło do naruszenia
([lista organów](https://www.edpb.europa.eu/about-edpb/about-edpb/members_en)).

## Dzieci

CoupleMovie nie jest przeznaczone dla osób poniżej 16 lat, niezależnie od kraju. Jeśli uważasz, że konto założyło
dziecko, napisz do nas, a je usuniemy.

## Zmiany

Gdy zmieni się sposób, w jaki używamy danych, zaktualizujemy tę stronę, a o ważnych zmianach powiemy ci w aplikacji.
`,
    terms: (v) => `
## Usługa

CoupleMovie pomaga parom i grupom wspólnie wybierać filmy i seriale. Prowadzi je osoba prywatna, a nie firma. Zakładając
konto, akceptujesz ten regulamin i Politykę prywatności.

## Twoje konto

Musisz mieć co najmniej 16 lat. Chroń swoje hasło: odpowiadasz za to, co dzieje się na twoim koncie. Jedno konto dla
jednej osoby. Możesz je usunąć w każdej chwili na stronie Profil.

## Plany i ceny

Ceny podajemy w dolarach amerykańskich. Przed zapłatą zobaczysz pełną cenę razem z podatkiem, w tym VAT, jeśli cię obowiązuje.

- **Darmowy**: bez opłat, z dziennymi i tygodniowymi limitami podanymi na stronie Cennik.
- **Solo**: ${v.price.soloMonth} miesięcznie lub ${v.price.soloYear} rocznie.
- **Duo**: ${v.price.duoMonth} miesięcznie lub ${v.price.duoYear} rocznie. Płaci jedna osoba, a z Duo korzystacie oboje,
  także we wspólnej przestrzeni, dopóki wasze konta są połączone.
- **Grupa**: ${v.price.group} miesięcznie, liczba miejsc w cenie: ${v.includedSlots} (razem z organizatorem), plus
  ${v.price.extraSlot} miesięcznie za każdą dodatkową osobę. Najwięcej miejsc: ${v.maxSlots}. Płaci organizator, a
  z funkcji grupy korzystają wszyscy, dopóki do niej należą.

Limity każdego planu są na stronie Cennik i mogą się zmieniać. Jeśli zmiana pogorszy płatny plan, powiemy ci o tym
wcześniej.

**Płatności jeszcze nie działają.** Na razie dostępny jest tylko darmowy plan, okres próbny Duo i opisany niżej
plan na próbę bez opłat. Wybór planu na stronie Cennik mówi nam tylko, że cię interesuje: to nie jest zamówienie.

## Darmowy okres próbny

Długość darmowego okresu próbnego Duo w dniach: ${v.trialDays}. Karta nie jest potrzebna. Każde konto może z niego
skorzystać **jeden raz**. Potem automatycznie wracasz do poprzedniego planu i nic nie zapłacisz.

Dopóki płatności nie działają, możesz też włączyć za darmo **jeden** wybrany płatny plan. Liczba dni: ${v.unlockDays}. Karta
nie jest potrzebna, a każde konto może z tego skorzystać raz. Plan wyłączy się sam i nic nie zapłacisz.

## Odnowienie i rezygnacja

Płatne plany odnawiają się automatycznie co miesiąc lub co rok, dopóki nie zrezygnujesz. Zrobisz to w każdej chwili na
stronie Profil. Plan działa do końca opłaconego okresu, a za jego niewykorzystaną część nie zwracamy pieniędzy, chyba że
wymaga tego prawo. Usunięcie konta od razu kończy każdą subskrypcję.

Jeśli mieszkasz w UE, możesz odstąpić od zakupu w ciągu 14 dni bez podawania przyczyny: napisz na ${v.contact}. Przy
płatności zapytamy, czy plan ma ruszyć od razu. Jeśli się zgodzisz, a potem odstąpisz w ciągu tych 14 dni, zwrócimy cenę
pomniejszoną o część za dni, w których plan już działał.

## Funkcje AI

Czat AI, wyszukiwanie AI, propozycje „Zaskocz mnie” i część tłumaczeń tworzy AI. Mogą być błędne, nieaktualne albo nie
w twoim guście i nie są profesjonalną poradą. Ważne rzeczy, takie jak ograniczenia wiekowe czy miejsce, gdzie można
obejrzeć film, sprawdzaj samodzielnie. Nie podawaj na czacie wrażliwych danych osobowych.

## Czego nie wolno

Nie wolno: łamać prawa; nękać innych ani się pod nich podszywać; umieszczać treści nienawistnych, seksualnych lub
brutalnych w nazwach, notatkach i na czacie; obchodzić limitów planu, limitów zapytań ani zabezpieczeń; masowo pobierać
danych aplikacji lub danych o filmach; przeciążać usługi; używać AI do tworzenia treści w innych celach. Konta, które to
robią, możemy zawiesić lub zamknąć.

## Pary, grupy i zaproszeni goście

To ty decydujesz, z kim łączysz konto i kogo zapraszasz. To, co udostępniasz w parze lub grupie (listy, odkryte oceny,
głosy, wieczory filmowe), widzą jej członkowie. Z linkiem z zaproszeniem każdy może dołączyć do swipe na żywo jako gość
z podaną nazwą, dopóki link nie wygaśnie lub go nie unieważnisz. Wysyłaj go więc tylko osobom, którym ufasz.

## Dane o filmach

Informacje o filmach, plakaty, tłumaczenia i dane o streamingu pochodzą z TMDB, JustWatch (przez TMDB) i OMDb. Nie
gwarantujemy, że są pełne i poprawne ani że film jest dostępny tam, gdzie podano. Zobacz „Źródła danych” poniżej.

## Nasza odpowiedzialność

Dbamy o to, żeby CoupleMovie działało, a twoje dane były bezpieczne, ale udostępniamy usługę taką, jaka jest, i nie
gwarantujemy, że zawsze będzie dostępna i wolna od błędów. W zakresie, na jaki pozwala prawo, nie odpowiadamy za szkody
pośrednie, a nasza łączna odpowiedzialność wobec ciebie jest ograniczona do kwoty zapłaconej nam w ostatnich 12
miesiącach. Te ograniczenia nie dotyczą szkód wyrządzonych umyślnie lub przez rażące niedbalstwo, uszczerbku na zdrowiu
i śmierci ani sytuacji, w których prawo ich zabrania. Nic tutaj nie ogranicza twoich praw konsumenta.

## Zmiany i zakończenie

Możemy zmienić ten regulamin. O ważnych zmianach powiemy ci w aplikacji, zanim zaczną obowiązywać. W każdej chwili
możesz przestać korzystać z CoupleMovie i usunąć konto.

## Prawo i kontakt

Do tego regulaminu stosuje się prawo kraju, w którym mieszkasz, i tam możesz też zwrócić się do sądu. Najpierw jednak
napisz do nas, żebyśmy mogli spróbować rozwiązać sprawę razem: ${v.contact}.

Regulamin i Polityka prywatności są dostępne po angielsku, polsku, ukraińsku, hiszpańsku i francusku. Jeśli wersje się
różnią, obowiązuje angielska, chyba że prawo kraju, w którym mieszkasz, stanowi inaczej.

## Źródła danych

**This product uses the TMDB API but is not endorsed or certified by TMDB.** To znaczy, że CoupleMovie korzysta z API
TMDB, ale TMDB go nie poleca ani nie certyfikuje. Filmy na czasie, przetłumaczone tytuły i opisy, dane o serialach
i serwisach streamingowych pochodzą z [The Movie Database (TMDB)](https://www.themoviedb.org/).

**Dane o streamingu dostarcza [JustWatch](https://www.justwatch.com/)** przez TMDB.

Szczegóły filmów (fabuła, obsada, czas trwania, plakaty, ocena IMDb) pochodzą z [OMDb API](https://www.omdbapi.com/) na
licencji [CC BY-NC 4.0](https://creativecommons.org/licenses/by-nc/4.0/). IMDb jest znakiem towarowym IMDb.com, Inc.;
CoupleMovie nie jest powiązane z IMDb.
`,
    storage: () => `
## Bez śledzących plików cookie

Samo CoupleMovie **nie zapisuje żadnych plików cookie** i nie używa zewnętrznych narzędzi analitycznych, reklamowych ani
śledzących.
Dlatego nie ma tu banera o cookie: wszystko, co opisujemy niżej, jest niezbędne do działania funkcji, z których korzystasz.

Cloudflare, które dostarcza stronę, może zapisać krótkotrwały plik cookie związany z bezpieczeństwem (np. \`__cf_bm\`, do
30 minut), żeby odróżnić ludzi od botów. Nie służy on do śledzenia
([pliki cookie Cloudflare](https://developers.cloudflare.com/fundamentals/reference/policies-compliances/cloudflare-cookies/)).

## Co zapisuje twoja przeglądarka

**Pamięć lokalna** (do wylogowania lub wyczyszczenia):

- \`jwt\`: dzięki niemu nie musisz logować się za każdym razem. Znika po wylogowaniu.
- \`lang\`: wybrany język.
- \`cm_guest_invite\`: dostęp gościa, gdy dołączasz do swipe na żywo z zaproszenia.
- \`cm_install_dismissed\`: informacja, że karta „zainstaluj aplikację” została zamknięta.

**Pamięć sesji** (znika po zamknięciu karty przeglądarki): \`couple_movie_chat_*\`, czat AI widoczny na ekranie.

**Pamięć podręczna service workera**: pliki samej aplikacji, żeby otwierała się bez internetu. Nie ma tam danych osobowych.

**Subskrypcja push**: tylko jeśli zezwolisz na powiadomienia. Zarządzasz nią w przeglądarce i na stronie Profil.

Wszystko to możesz w każdej chwili wyczyścić w ustawieniach przeglądarki. Potem trzeba będzie zalogować się ponownie.
`,
};
