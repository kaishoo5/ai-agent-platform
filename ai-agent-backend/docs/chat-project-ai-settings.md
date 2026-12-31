# Project AI settings

## Deployment

After the PR #26 project tables exist, run `sql/alter-chat-project-ai-settings.sql` (adds nullable instructions, default persona and Text/Vision model columns plus index and restrictive persona FK; the FK statement matches the existing role table charset/collation). Then run `sql/alter-chat-room-persona-mode.sql` (nullable mode). Run the FK addition once. Restart the backend with its existing ddl-auto=validate. No existing rows are rewritten, and no example data is seeded.

## Inheritance and safety

- Text and Vision resolve independently: explicit room provider/model > project provider/model > global defaults. NULL pairs inherit. The existing model catalog, provider/vision validation and no-fallback routing are reused. Local/cloud accounting remains at the existing provider HTTP boundary.
- Room role states: DIRECT = saved role, NONE = explicitly no role, INHERIT = project default if assigned, otherwise current global default. Legacy rows with NULL mode use their old PERSONA_ID (non-null direct, null none); normal new general rooms still snapshot the global default at creation. New project rooms inherit without copying role ID. An inherited room moved to general retains its inheritance mode and resolves the global default, which also permits inheriting a later destination project. Direct and NONE stay unchanged on moves or project deletion.
- Existing project records have no common instructions or defaults. Project AI settings are edited separately from project metadata. Role removal clears directly assigned room roles and project default references transactionally; restrictive FK and role-row lock prevent dangling project links. Existing active-room role deletion guard includes inherited rooms using the role.
- ChatPersonaService snapshots immutable project instructions, effective role instructions and Text/Vision model IDs within its existing synchronized admission/short transaction. Project setting edits are allowed during SSE; admitted requests and all tool rounds retain the snapshot. Moves/deletion still use PR #26's active-room guards.
- The project and role instructions are separate user-preference sections inserted only at the ordinary chat provider boundary (authoritative system policy, project, role, existing conversation/user). The original message list/tool definitions are unchanged. Project instructions are fetched server-side from room membership; no project or instruction is accepted from a chat request. No extra model call. All internal title/RAG/embedding/Memory/video/structured jobs retain their old requests and global model policies.
- No project-wide data access or file/Memory/RAG sharing. Existing authorization and Tool guards are unchanged. User authored prompts are not a security boundary; real enforcement remains in backend access and tool guards. The existing single-JVM SSE lease model is unchanged; cross-instance leases are not implemented.

## UI

Open the project menu → AI 설정. Edit instructions (12,000 UTF-16 characters maximum), default role, independent Text/Vision settings. Reset clears the draft to inherited values; save explicitly persists it. The chat header model selector and role selector display source labels. Chat role selection offers inherit, explicit none and named direct role. Room model reset clears both local overrides. Project default selection does not change stored room overrides.
