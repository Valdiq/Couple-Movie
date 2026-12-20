// IMP-17: staging load test for CoupleMovie. Runs from .github/workflows/staging-load-test.yml (never production).
// 100 virtual users: 80 browse (search incl. non-English queries, film details, favourites, the shared list,
// recommendations, compatibility, Surprise Me, group pages) and 20 drive a couple each through a live swipe session
// (both partners open the event stream, join and swipe). No Vertex AI endpoint is called (AI chat and AI search are
// left out), and no endpoint that calls OMDb or TMDB (search, search-all, trending): only our own database and CPU.
//
// Env: BASE_URL (staging API), TOKENS_FILE (JSON from POST /api/admin/loadtest/tokens), PROFILE=full|smoke.
import http from 'k6/http';
import exec from 'k6/execution';
import { check, sleep } from 'k6';
import { Rate } from 'k6/metrics';
import { SharedArray } from 'k6/data';

const BASE = (__ENV.BASE_URL || '').replace(/\/$/, '');
const PROFILE = __ENV.PROFILE || 'full';
const DATA = JSON.parse(open(__ENV.TOKENS_FILE || './tokens.json'));
const USERS = new SharedArray('users', () => DATA.users);
const FILMS = new SharedArray('films', () => DATA.films);

// Every 5th virtual user drives a couple through live swipe, using the last users of the seed.
const SWIPER_EVERY = 5;

const STAGES = PROFILE === 'smoke'
  ? [{ duration: '10s', target: 5 }, { duration: '40s', target: 5 }, { duration: '10s', target: 0 }]
  : [{ duration: '2m', target: 100 }, { duration: '10m', target: 100 }, { duration: '2m', target: 0 }];

const ENDPOINTS = ['search', 'autocomplete', 'filter', 'by_emotions', 'details', 'favorites_list', 'favorites_check',
  'favorites_add', 'favorites_remove', 'shared_list', 'shared_stats', 'shared_add', 'shared_remove',
  'recommendations', 'compatibility', 'group_compatibility', 'surprise', 'group_surprise', 'group_page',
  'swipe_start', 'swipe_join', 'swipe', 'swipe_state', 'swipe_end'];

const thresholds = {
  'http_req_duration{type:read}': ['p(95)<800'],
  'http_req_duration{type:write}': ['p(95)<1500'],
  'http_req_failed{type:read}': ['rate<0.01'],
  'http_req_failed{type:write}': ['rate<0.01'],
  sse_errors: ['rate<0.01'],
  checks: ['rate>0.99'],
};
// A no-op threshold per endpoint makes k6 keep its own timings, for the per-endpoint table of the summary.
for (const name of ENDPOINTS) {
  thresholds[`http_req_duration{name:${name}}`] = ['max>=0'];
  thresholds[`http_req_failed{name:${name}}`] = ['rate>=0'];
}

export const options = {
  scenarios: { journeys: { executor: 'ramping-vus', startVUs: 0, stages: STAGES, gracefulRampDown: '60s' } },
  thresholds,
  summaryTrendStats: ['avg', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
  // Tokens never reach the output: no request bodies or headers are logged.
  noConnectionReuse: false,
  userAgent: 'couple-movie-loadtest/1 (k6)',
};

const sseErrors = new Rate('sse_errors');
// Writes that may legitimately meet a partner's concurrent change (already added, already removed).
const WRITE_OK = http.expectedStatuses({ min: 200, max: 299 }, 404, 409);

const QUERIES = ['love', 'star', 'night', 'war', 'amour', 'la vita è bella', 'amélie', 'miłość', 'przygoda',
  'Liebe', 'Sommer', 'corazón', 'la casa', 'любов', 'війна', 'любовь', 'город', 'été', 'coração', 'notte'];
const PREFIXES = ['th', 'lo', 'ma', 'st', 'dr', 'mi', 'кі', 'la', 'be', 'wo'];
const GENRES = ['Drama', 'Comedy', 'Thriller', 'Romance', 'Animation', 'Horror', 'Sci-Fi'];
const EMOTIONS = ['happy', 'sad', 'romantic', 'excited', 'nostalgic', 'scared'];

export function setup() {
  // Hard guard: the staging Cloud Run service, or a local app for a smoke check. Never production.
  const staging = /^https:\/\/couple-movie-api-staging-[a-z0-9-]+(\.[a-z0-9-]+)*\.run\.app$/.test(BASE);
  const local = /^http:\/\/(localhost|127\.0\.0\.1|host\.docker\.internal)(:\d+)?$/.test(BASE);
  if (!staging && !local) {
    throw new Error(`BASE_URL must be the staging Cloud Run service or a local app, got ${BASE}`);
  }
  // Browsers use users 1..99, swipers the last 40 (20 couples).
  if (PROFILE === 'full' && USERS.length < 140) {
    throw new Error(`Need at least 140 seeded users, got ${USERS.length}`);
  }
  if (FILMS.length === 0) {
    throw new Error('The film pool is empty');
  }
}

const pick = (list) => list[Math.floor(Math.random() * list.length)];
const think = (min, max) => sleep(min + Math.random() * (max - min));

function params(user, name, type, extra = {}) {
  return Object.assign({
    headers: { Authorization: `Bearer ${user.token}`, 'Content-Type': 'application/json' },
    tags: { name, type },
    timeout: '30s',
  }, extra);
}

function get(user, path, name) {
  const res = http.get(`${BASE}${path}`, params(user, name, 'read'));
  check(res, { [`${name} 2xx`]: (r) => r.status >= 200 && r.status < 300 });
  return res;
}

function write(method, user, path, body, name) {
  const res = http.request(method, `${BASE}${path}`, body === null ? null : JSON.stringify(body),
    params(user, name, 'write', { responseCallback: WRITE_OK }));
  check(res, { [`${name} ok`]: (r) => (r.status >= 200 && r.status < 300) || r.status === 404 || r.status === 409 });
  return res;
}

function json(res) {
  try {
    return res.json();
  } catch (e) {
    return null;
  }
}

export default async function () {
  const vu = exec.vu.idInTest;
  if (vu % SWIPER_EVERY === 0) {
    await liveSwipe(vu);
  } else {
    browse(USERS[(vu - 1) % USERS.length]);
  }
}

function browse(user) {
  const q = encodeURIComponent(pick(QUERIES));
  get(user, `/api/v1/movies/advanced-search?query=${q}&page=0&size=20`, 'search');
  think(1, 3);
  get(user, `/api/v1/movies/autocomplete?query=${encodeURIComponent(pick(PREFIXES))}&limit=5`, 'autocomplete');
  think(0.5, 1.5);
  if (Math.random() < 0.5) {
    get(user, `/api/v1/movies/filter?genres=${pick(GENRES)}&page=0&size=15`, 'filter');
  } else {
    get(user, `/api/v1/movies/by-emotions?emotions=${pick(EMOTIONS)}&page=0&size=20`, 'by_emotions');
  }
  think(1, 3);

  // Film details only for films complete in our database, so no request falls through to OMDb.
  const film = pick(FILMS);
  get(user, `/api/v1/movies/${film}`, 'details');
  get(user, `/api/v1/favorites/check/${film}`, 'favorites_check');
  think(1, 4);

  if (Math.random() < 0.4) {
    write('POST', user, '/api/v1/favorites', { imdb_id: film }, 'favorites_add');
    think(1, 3);
    get(user, '/api/v1/favorites', 'favorites_list');
    think(1, 2);
    write('DELETE', user, `/api/v1/favorites/${film}`, null, 'favorites_remove');
  } else {
    get(user, '/api/v1/favorites', 'favorites_list');
  }
  think(1, 3);

  get(user, '/api/v1/couple/movies', 'shared_list');
  if (Math.random() < 0.3) {
    const shared = pick(FILMS);
    write('POST', user, '/api/v1/couple/movies', { imdb_id: shared }, 'shared_add');
    think(1, 3);
    get(user, '/api/v1/couple/movies/stats', 'shared_stats');
    write('DELETE', user, `/api/v1/couple/movies/${shared}`, null, 'shared_remove');
  }
  think(1, 3);

  if (Math.random() < 0.3) {
    get(user, '/api/v1/movies/recommendations', 'recommendations');
    think(2, 5);
  }
  if (Math.random() < 0.4) {
    get(user, '/api/v1/taste/couple', 'compatibility');
    think(1, 3);
  }
  if (Math.random() < 0.4) {
    write('POST', user, '/api/v1/surprise', { who: Math.random() < 0.5 ? 'COUPLE' : 'ME' }, 'surprise');
    think(2, 5);
  }
  if (user.groupId && Math.random() < 0.3) {
    get(user, `/api/v1/group-watch/${user.groupKey}`, 'group_page');
    get(user, `/api/v1/taste/groups/${user.groupId}`, 'group_compatibility');
    write('POST', user, `/api/v1/surprise/groups/${user.groupId}`, {}, 'group_surprise');
    think(1, 3);
  }
  think(2, 6);
}

// The event stream stays open while the couple swipes. k6 has no SSE client, so the stream is an async request that
// ends at its timeout (error 1050, expected); anything else (4xx, 5xx, reset) counts as an SSE error.
function openStream(user, sessionId, seconds) {
  return http.asyncRequest('GET', `${BASE}/api/v1/live-swipe/sessions/${sessionId}/events`, null, {
    headers: { Authorization: `Bearer ${user.token}`, Accept: 'text/event-stream' },
    tags: { name: 'swipe_events', type: 'sse' },
    timeout: `${seconds}s`,
    responseCallback: http.expectedStatuses(200),
  }).then((res) => {
    sseErrors.add(!(res.status === 200 || res.error_code === 1050));
  }, () => sseErrors.add(true));
}

async function liveSwipe(vu) {
  const c = vu / SWIPER_EVERY - 1;
  const first = USERS[USERS.length - 2 - 2 * c];
  const second = USERS[USERS.length - 1 - 2 * c];
  // The partners take turns starting, which halves each one's start count (limit: 30 per hour).
  const [a, b] = exec.vu.iterationInScenario % 2 === 0 ? [first, second] : [second, first];
  const started = write('POST', a, '/api/v1/live-swipe/sessions', { kind: 'COUPLE' }, 'swipe_start');
  const session = json(started);
  if (started.status !== 201 || !session || !session.id) {
    think(10, 20);
    return;
  }
  const cards = (session.cards || []).slice(0, 20);
  const streamSeconds = 15 + cards.length * 2;
  const streams = [openStream(a, session.id, streamSeconds)];
  think(1, 2);
  write('POST', b, `/api/v1/live-swipe/sessions/${session.id}/join`, null, 'swipe_join');
  streams.push(openStream(b, session.id, streamSeconds - 2));
  for (const card of cards) {
    write('POST', a, `/api/v1/live-swipe/sessions/${session.id}/swipes`, { imdbId: card.imdbId, liked: Math.random() < 0.5 }, 'swipe');
    think(0.3, 0.8);
    write('POST', b, `/api/v1/live-swipe/sessions/${session.id}/swipes`, { imdbId: card.imdbId, liked: Math.random() < 0.5 }, 'swipe');
    think(0.3, 0.8);
  }
  get(b, `/api/v1/live-swipe/sessions/${session.id}`, 'swipe_state');
  write('POST', a, `/api/v1/live-swipe/sessions/${session.id}/end`, null, 'swipe_end');
  await Promise.all(streams);
  think(10, 20);
}

function metricRow(data, selector, label) {
  const m = data.metrics[`http_req_duration{${selector}}`];
  if (!m || !m.values) {
    return null;
  }
  const v = m.values;
  const failed = data.metrics[`http_req_failed{${selector}}`];
  const errors = failed && failed.values ? `${(failed.values.rate * 100).toFixed(2)}%` : '-';
  const fmt = (x) => (x === undefined ? '-' : `${Math.round(x)}`);
  return `| ${label} | ${fmt(v.med)} | ${fmt(v['p(95)'])} | ${fmt(v['p(99)'])} | ${fmt(v.max)} | ${errors} |`;
}

function thresholdLines(data) {
  const lines = [];
  for (const [key, m] of Object.entries(data.metrics)) {
    if (!m.thresholds || key.includes('{name:')) {
      continue;
    }
    for (const [rule, result] of Object.entries(m.thresholds)) {
      lines.push(`| \`${key}\` | \`${rule}\` | ${result.ok ? 'pass' : '**FAIL**'} |`);
    }
  }
  return lines;
}

export function handleSummary(data) {
  const reqs = data.metrics.http_reqs ? data.metrics.http_reqs.values : { count: 0, rate: 0 };
  const lines = [
    `## Load test (${PROFILE})`,
    '',
    `Requests: ${reqs.count} (${(reqs.rate || 0).toFixed(1)}/s). Max VUs: ${data.metrics.vus_max ? data.metrics.vus_max.values.max : '-'}.`,
    '',
    '| Threshold | Rule | Result |', '|---|---|---|',
    ...thresholdLines(data),
    '',
    '| Endpoint | median ms | p95 ms | p99 ms | max ms | errors |', '|---|---|---|---|---|---|',
    metricRow(data, 'type:read', 'all reads'),
    metricRow(data, 'type:write', 'all writes'),
    ...ENDPOINTS.map((n) => metricRow(data, `name:${n}`, n)),
  ].filter((l) => l !== null);
  const md = lines.join('\n') + '\n';
  return {
    stdout: md,
    'summary.md': md,
    'summary.json': JSON.stringify(data, null, 1),
  };
}
