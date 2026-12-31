# AI Usage Dashboard

## Before deployment

Execute `sql/create-ai-usage-dashboard.sql` on the application MariaDB database before launching the new backend. It creates `ai_usage_log` and `ai_usage_price` only, with no foreign key to chat rooms. Hibernate schema validation remains unchanged. No existing or historical logs are backfilled.

## Collection and grouping

- Actual inference HTTP boundaries: Gemini REST v1beta generateContent and streamGenerateContent (including brief and video file analysis), Ollama REST /api/chat (stream and non-stream), /api/embed.
- Each explicit HTTP attempt has its own opaque ID; retries create separate rows. Unsubmitted calls (for example a missing Gemini key), catalog/status requests, file upload/delete, external search, and non-model work are excluded. Transport-internal retries invisible to the client are not separately counted.
- Each chat invocation creates an opaque request ID, propagated to tool rounds, RAG, memory/title callbacks, and video worker pools. Separately submitted file analysis jobs get their own request ID and room ID. A direct standalone request without a room has a null room ID.
- A first response with a provider-declared tool call is classified TOOL_CALLING; subsequent tool rounds are tagged explicitly. Natural language/vision requests use CHAT/VISION. Internal calls are tagged at their caller; unexpected paths use OTHER.
- One latest valid reported usage snapshot per stream (never sum intermediate cumulative events). No token counting API calls. Missing fields are null. Ollama total is an exact sum only when both input and output are reported; embedding total may be null. Provider durations use nanoseconds and wall time uses milliseconds. Output tokens/s = output tokens × 1e9 / eval duration (when both are available and duration > 0).
- A bounded background writer records terminal success/failure/cancellation; it does not block SSE waiting for database writes. A queue overflow, process termination, or DB failure can lose log records, with a sanitized warning. No full prompts, responses, attachments, or credentials are persisted.

## Price estimates

Enter exact Gemini API model ID (without `gemini:`) and standard paid-tier USD rates per million tokens. No rate rows are seeded automatically. Source: [Gemini Developer API pricing](https://ai.google.dev/gemini-api/docs/pricing), accessed 2026-12-31. For illustration at that access time: gemini-3.5-flash-lite standard paid text/image/video/audio input $0.30, output (including thinking) $2.50, cache read $0.03 per million tokens. Verify current rates before saving.

For supported calls: ((prompt − reported cached) × input rate + reported cached × cache read rate + (candidate + thought) × output rate) / 1,000,000, using BigDecimal. If a long-context threshold is configured and exceeded, the long-context rates apply to all tokens in that request. Cost and note are materialized using the pricing snapshot at admission, not recomputed after edits.

Raw omitted fields remain null. Where cached count was not reported, the cost uses the full input rate without discount and is marked NO_CACHE_DISCOUNT_REPORTED; it is an upper estimate, not evidence of a zero cache hit. Missing thoughts are only priced when the reported total reconciles exactly without additional tokens. No estimate for missing required counts, unsupported billing types, non-standard service tiers, unsupported media pricing, positive provider tool-use prompt count, or failed/cancelled Gemini calls. The optional same-modality-rate setting must only be used for models with a verified identical input tariff. Non-text outputs, cache storage/write charges, grounding charges, taxes, free quotas and actual provider billing adjustments are not covered. Explicit Ollama cloud tags are unpriced; local API cost is zero, excluding hardware/electricity. USD/KRW conversion uses only the user-entered rate. Provider billing systems remain the source of truth.

Sources: [Gemini response usage metadata](https://ai.google.dev/api/generate-content#UsageMetadata), [context caching](https://ai.google.dev/gemini-api/docs/caching), [Ollama chat](https://docs.ollama.com/api/chat), [Ollama embed](https://docs.ollama.com/api/embed). The repository calls these REST APIs, not a versioned provider SDK; the user's installed Ollama runtime version was not accessed.

## Dashboard

Settings → AI 사용량. Log time is stored UTC and date filters use Asia/Seoul inclusive calendar dates converted to a half-open UTC range. Today/month cards respect provider/model/purpose/request filters. Group aggregates and detailed pages are computed in MariaDB; missing token/cost counts are shown separately. Charts use CSS bars with no new dependency. History has 20 records per page; room grouping is top 100, model choices up to 1000, period at most 367 days. Clicking a request ID filters to related model calls. Deleted rooms retain their opaque ID.
