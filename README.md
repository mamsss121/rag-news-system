# RAG News System

Fetches news from external APIs every day, classifies each article's sentiment, turns it into a vector embedding, stores it in OpenSearch, and serves a REST API for **semantic search**: queries are matched by meaning, not by keywords.

**Stack:** Java 21 · Spring Boot 4 · OpenSearch 3 (k-NN) · all-MiniLM-L6-v2 embeddings (ONNX, in-process) · Docker Compose

```
 External APIs                news-ingestion-service                         OpenSearch               search-service
┌──────────────┐   HTTP    ┌──────────────────────────────────────────┐   bulk   ┌──────────────┐  k-NN   ┌─────────────────┐   REST
│ NewsAPI.org  │ ────────► │ Scheduler (cron per source)              │ ───────► │ news_articles│ ◄────── │ GET /search?q=  │ ◄──── client
│ The Guardian │           │ Fetch → Parse → Sentiment → Embed → Store│          │ text + meta  │         │ embed query     │
│ … (config)   │           └───────────────────┬──────────────────────┘          │ knn_vector   │         │ top-k by cosine │
└──────────────┘                               │ after each run                  └──────────────┘         └─────────────────┘
        ▲                                      ▼
 config/sources.yaml                   data/metrics.json
```

---

## Quick start (Docker)

Requirements: Docker with Compose v2 and about 3 GB of free memory for Docker.

1. **Add API keys.** Both are free developer keys:
   - NewsAPI: https://newsapi.org/register
   - The Guardian: https://open-platform.theguardian.com/access/

   ```bash
   cp .env.example .env
   # edit .env and set NEWS_API_KEY and GUARDIAN_API_KEY
   ```

2. **Start everything:**
   ```bash
   docker compose up -d --build
   ```
   The first build downloads dependencies and takes a few minutes. Compose starts OpenSearch first; both services wait until it is healthy. The ingestion service then fetches every source once right away (`INGESTION_RUN_ON_STARTUP=true`) and after that follows each source's daily schedule.

3. **Watch the first ingestion:**
   ```bash
   docker compose logs -f news-ingestion
   ```
   Expect one line per source, such as `Source 'NewsAPI' done in 1640 ms: fetched=33 positive=7 negative=12 neutral=14 indexed=33 …`.

   (Ctrl+C stops following the logs; the services keep running.)

4. **Search:**
   ```bash
   curl "localhost:8080/search?q=stock%20market%20crash&size=3"
   ```
   Results depend on the day's news. The search always returns the nearest articles, so with only about 80 indexed after the first run, the lower-scored ones may be unrelated to the query.

5. **Read the metrics:**
   ```bash
   cat data/metrics.json
   ```
   Or open the dashboard at http://localhost:8081.

Stop with `docker compose down`. Indexed articles are kept in the `opensearch-data` volume; add `-v` to delete them too.

---

## Running locally without Docker (development)

Requirements: Java 21 and Maven 3.9. OpenSearch still runs in Docker.

```bash
docker compose up -d opensearch
mvn install -DskipITs                           # build all modules and run the unit tests

# ingestion (from the repository root, so config/sources.yaml is found)
set -a; source .env; set +a
INGESTION_RUN_ON_STARTUP=true mvn -pl news-ingestion-service spring-boot:run

# search (in another terminal)
mvn -pl search-service spring-boot:run
```

---

## Configuration

### News sources: `config/sources.yaml`

Each block under `sources` is one API. **Adding a source means adding a block. No code changes, no rebuild:** restart the ingestion service (`docker compose restart news-ingestion`).

```yaml
sources:
  - name: "TheGuardian"                       # stored in the "source" field of each article
    url: "https://content.guardianapis.com/search"
    params:                                   # query parameters
      api-key: "${GUARDIAN_API_KEY:}"         # ${VAR} / ${VAR:default} come from the environment
      show-fields: "trailText"
      page-size: "50"
    schedule: "0 15 8 * * *"                  # cron: second minute hour day month weekday
    articlesPath: "$.response.results"        # JSONPath to the list of articles
    responseMapping:                          # JSONPath of each field inside one article
      title: "$.webTitle"
      content: "$.fields.trailText"
      url: "$.webUrl"
      timestamp: "$.webPublicationDate"
```

| Key | Required | Description |
|---|---|---|
| `name` | yes | Unique source name |
| `url` | yes | Endpoint, called with HTTP GET |
| `schedule` | yes | Spring cron expression (6 fields, seconds first) |
| `responseMapping.title` | yes | JSONPath of the title |
| `responseMapping.content` / `url` / `timestamp` | no | JSONPath of the body, link and publication date (ISO-8601 or RFC-1123) |
| `articlesPath` | no | JSONPath of the article array; default `$` |
| `params` | no | Query parameters |
| `headers` | no | HTTP headers, for APIs that take the key in a header |
| `enabled` | no | `false` switches the source off; default `true` |

At startup each block is validated. A block with a missing required key, an invalid cron expression or an **unknown key** (usually a typo) is skipped with an error that names the problem, for example `unknown key 'enable' (did you mean 'enabled'?)`. The other sources still run. The file includes a commented-out example block for a further source (GNews).

### Environment variables

| Variable | Default | Used by | Description |
|---|---|---|---|
| `NEWS_API_KEY` | – | ingestion | NewsAPI key |
| `GUARDIAN_API_KEY` | – | ingestion | The Guardian key |
| `INGESTION_RUN_ON_STARTUP` | `false` (`true` in Compose) | ingestion | Ingest all sources once at startup |
| `SOURCES_CONFIG` | `config/sources.yaml` | ingestion | Path of the sources file |
| `METRICS_FILE` | `data/metrics.json` | ingestion | Path of the metrics file |
| `TZ` | `UTC` | ingestion (Docker) | Time zone of the cron schedules |
| `OPENSEARCH_HOST` / `OPENSEARCH_PORT` / `OPENSEARCH_SCHEME` | `localhost` / `9200` / `http` | both | OpenSearch connection |
| `OPENSEARCH_USERNAME` / `OPENSEARCH_PASSWORD` | – | both | Optional basic auth |
| `OPENSEARCH_INDEX` | `news_articles` | both | Index name |
| `SEARCH_PORT` | `8080` | Compose | Host port of the search API |
| `DASHBOARD_PORT` | `8081` | ingestion, Compose | Port of the metrics dashboard |

Retry policy, HTTP timeouts, the sentiment threshold and search limits are set in each service's `application.yml` (`ingestion.*`, `search.*`) and can be overridden the usual Spring Boot way.

---

## Search API

### `GET /search`

| Parameter | Required | Description |
|---|---|---|
| `q` | yes | Free-text query, up to 500 characters |
| `page` | no | Page number, starting at 1 (default 1) |
| `size` | no | Results per page, 1–50, default 10 |

```bash
curl "localhost:8080/search?q=stock%20market%20crash&size=1"
```

```json
{
  "query": "stock market crash",
  "page": 1,
  "size": 1,
  "count": 1,
  "total": 83,
  "totalPages": 83,
  "hasNext": true,
  "results": [
    {
      "id": "07ce5eae10a3de46…",
      "title": "Tech Leads Rebound in Stocks, Bitcoin Extends Drop: Markets Wrap",
      "content": "Technology stocks drove US equity futures higher…",
      "url": "https://www.bloomberg.com/news/articles/…",
      "source": "NewsAPI",
      "timestamp": "2026-12-16T09:37:37Z",
      "sentiment": "positive",
      "score": 0.7523
    }
  ]
}
```

Results are ordered by `score`, the cosine similarity between the query and the article mapped to the range 0–1. A score of 1 means the same meaning and 0.5 means unrelated; good matches between a short query and a headline typically score 0.65–0.80. The search always returns the nearest articles, so when nothing in the index is really about the query, the results are only loosely related and their scores sit near 0.6.

**Pagination:** `page=2&size=10` returns results 11–20. `count` is the number of results on this page, `total` the number available across all pages, and `hasNext` tells whether to ask for another page. A page past the last result returns an empty list. Up to the 200 nearest articles can be paged through (`search.max-results`). Every page is cut from that same list, because k-NN search is approximate and using a different depth per page could repeat or skip articles. `total` therefore counts reachable articles, not how many are truly about the query.

**Errors** use the standard problem format (`application/problem+json`):

| Status | When |
|---|---|
| 400 | `q` missing or blank, query too long, `size` outside 1–50, `page` below 1 or past the 200-result limit, or either one not a number |
| 503 | OpenSearch unreachable; recovers automatically once OpenSearch is back |

Health check: `GET /actuator/health`.

---

## Metrics

After **every** ingestion run, including failed ones, the ingestion service rewrites `data/metrics.json`. The totals are cumulative and survive restarts: the file is read back at startup. Each write replaces the whole file in one step, so readers never see a half-written file.

```json
{
  "total_fetched": 83,
  "positive_count": 26,
  "negative_count": 22,
  "neutral_count": 35,
  "failed_requests": 0,
  "total_indexed": 83,
  "index_failures": 0,
  "last_updated": "2026-12-17T14:02:49Z",
  "sources": {
    "NewsAPI":     { "total_fetched": 33, "positive_count": 7, "…": "…", "runs": 1, "last_run": "…" },
    "TheGuardian": { "total_fetched": 50, "positive_count": 19, "…": "…", "runs": 1, "last_run": "…" }
  }
}
```

| Field | Meaning |
|---|---|
| `total_fetched` | Articles received from the APIs, before cleanup |
| `positive_count` / `negative_count` / `neutral_count` | Articles classified, after dropping deleted articles and duplicates within the same API response |
| `failed_requests` | News API calls that still failed after all retries, or whose response could not be parsed. Problems after that, such as OpenSearch being down, are not counted here |
| `total_indexed` / `index_failures` | Fetched articles that were stored in OpenSearch / that could not be stored |
| `sources` | The same counters per source, with the number of runs and the time of the last run |

All article counts include repeats: an article fetched again on a later run is counted again, although the index keeps only one copy. The totals are therefore higher than the number of articles in the index.

### Dashboard

The ingestion service shows these metrics at **http://localhost:8081**: totals, the sentiment split overall and per source, and a table with every number per source. The page updates every 15 seconds and works in light and dark mode. It is plain HTML, CSS and JavaScript served by the service itself, with no external libraries.

The same data is available as JSON from `GET /metrics` on that port, in the format of `metrics.json`.

---

## How it works

**Ingestion pipeline** (one run per source, on that source's cron schedule):

1. **Fetch:** a generic HTTP client builds the request from the source config. Server errors (5xx), rate limiting (429), timeouts and network errors are retried with exponential backoff: 3 attempts in total, waiting 2 s and then 4 s. Client errors such as 401 (bad key) fail immediately, because retrying cannot fix them.
2. **Parse:** JSONPath expressions from the config pull out the fields. Text is cleaned (HTML tags and entities removed, NewsAPI's `[+123 chars]` marker stripped). Articles without a title or marked `[Removed]` are dropped, and duplicates within a response are merged.
3. **Sentiment:** each article is labeled positive, negative or neutral (see below).
4. **Embed:** `title + content` becomes a 384-dimensional vector, in batches of 32.
5. **Store:** documents are bulk-indexed. The document ID is a SHA-256 hash of the article URL, so fetching the same article again updates it instead of creating a duplicate.
6. **Metrics:** the run's counters are added to `metrics.json`.

A failure in one source is logged and counted but never stops the other sources. If a run of a source is still in progress when its next run is due, the new run is skipped.

**Index mapping** (`common/src/main/resources/news-index-mapping.json`): `title` and `content` are `text`; `source`, `sentiment` and `url` are `keyword`; `timestamp` is `date`; `embedding` is a `knn_vector` (384 dimensions, HNSW, Lucene engine, cosine similarity). The index is created at startup if it does not exist; if both services try at once, the second one waits until the index is ready and carries on. Both services wait up to 90 s for OpenSearch to be reachable first.

**Search:** the query is embedded with the same model, and OpenSearch's k-NN query returns the nearest article vectors, from which the requested page is cut.

---

## Design decisions

| Decision | Why |
|---|---|
| **Embeddings: all-MiniLM-L6-v2 running in-process (LangChain4j + ONNX Runtime)** | Real semantic search with no API key, no cost and no extra container. Both services use the same model from the shared module, which is required: query and article vectors must be comparable. It sits behind an `EmbeddingService` interface, so a hosted model (for example OpenAI) can replace it. |
| **Sentiment: word list behind a `SentimentAnalyzer` interface** | Fast, deterministic and easy to test and explain. It is a hand-written 529-word list tuned to news vocabulary, with negation handling ("not successful" counts as negative). Declaring another `SentimentAnalyzer` bean replaces it, for example with an ML model or an LLM. |
| **Maven multi-module with a shared `common` module** | The two services must share the document model, the embedding model and the OpenSearch setup. A shared module avoids duplicating that code while keeping two independently deployable services. |
| **Generic fetcher + JSONPath mapping** | Every API-specific detail lives in `sources.yaml`, so new sources need no code. |
| **Stable document IDs from the URL** | Re-running ingestion never creates duplicates. |
| **One Dockerfile for both services** (`--build-arg MODULE=…`) | Same build and runtime setup for both images; the runtime image runs as a non-root user. |

## Known limitations

- **Word-based sentiment misses context.** Sarcasm, quotes and words used critically can be misclassified: "how Trump rewrites who counts as *brilliant*" scores positive because of "brilliant". An ML classifier would do better, at the cost of a larger model.
- **Short texts.** NewsAPI's free tier and The Guardian return only a title and a summary, so embeddings and sentiment are based on those, not the full article.
- **NewsAPI free tier:** 100 requests a day; for development only.
- **OpenSearch runs without security** in `docker-compose.yml` (no TLS, no auth). That is for local development only; the services already support `https` and basic auth through the `OPENSEARCH_*` variables.
- **No relevance cut-off:** k-NN always returns the nearest articles, even when none is close to the query.

---

## Tests

```bash
mvn test      # unit tests, no Docker needed
mvn verify    # unit tests + integration tests, needs Docker running
```

The integration tests (`*IT`) start their own temporary OpenSearch with Testcontainers and remove it afterwards, so they never touch the data of the running stack. Skip them with `-DskipITs`, or skip all tests with `-DskipTests`.

**Unit tests**

| Module | Covered |
|---|---|
| `common` | Embedding vector size; similar texts score higher than unrelated ones; concurrent index creation |
| `news-ingestion-service` | Parsing both API formats, text and date cleanup, sentiment and negation, retry and backoff rules, API and indexing failures counted separately, metrics file and restart persistence, metrics endpoint, sources config validation |
| `search-service` | Response shape, paging, 400 and 503 errors |

**Integration tests**

| Test | Covered, with a real OpenSearch |
|---|---|
| `IngestionIT` | Articles from both API formats stored complete, re-ingesting without duplicates, API and indexing failures counted separately, two services creating the index at the same time, dashboard and metrics endpoint. Only the news APIs are replaced, by a local stub |
| `SearchIT` | Search by meaning without shared words, result fields, paging without repeats up to the result limit |

Some `WARN` and `ERROR` log lines during the tests are expected: the tests simulate failing APIs and misspelled config on purpose.

---

## Project structure

```
rag-news-system/
├── docker-compose.yml            # OpenSearch + both services
├── Dockerfile                    # builds either service (--build-arg MODULE=…)
├── .env.example                  # API keys template
├── config/sources.yaml           # news API sources: add new ones here
├── data/                         # metrics.json is written here
├── common/                       # shared module
│   └── src/main/java/…/common/
│       ├── model/                #   NewsDocument, Sentiment
│       ├── embedding/            #   EmbeddingService, MiniLmEmbeddingService
│       └── opensearch/           #   client factory, index creation
├── news-ingestion-service/
│   ├── src/main/java/…/ingestion/
│   │   ├── config/               #   sources.yaml loading and validation, settings
│   │   ├── fetcher/              #   generic HTTP client, retry with backoff
│   │   ├── parser/               #   JSONPath mapping, text and date normalization
│   │   ├── sentiment/            #   SentimentAnalyzer, word-list implementation
│   │   ├── storage/              #   bulk indexing
│   │   ├── metrics/              #   counters, metrics.json writer, GET /metrics
│   │   └── pipeline/             #   per-source pipeline and cron scheduling
│   └── src/main/resources/static/  # metrics dashboard page
└── search-service/
    └── src/main/java/…/search/
        ├── api/                  #   REST controller, errors
        ├── service/              #   k-NN search
        └── config/               #   search limits
```

## Troubleshooting

| Symptom | Fix |
|---|---|
| `HTTP 401 from 'NewsAPI'` or `'TheGuardian'` in the logs | The key is missing or wrong: check `.env`, then `docker compose up -d news-ingestion` to reload it |
| `Waiting for OpenSearch to become available` | Normal for up to about 30 s while OpenSearch boots |
| OpenSearch container exits right after starting | Give Docker more memory (at least 3 GB) |
| Port 8080, 8081 or 9200 already in use | Stop the other process. For the first two you can also pick another port: `SEARCH_PORT=8090 DASHBOARD_PORT=8091 docker compose up -d` |
| A source is skipped at startup | Read the `Skipping source '…'` error: it names the bad or unknown key |
