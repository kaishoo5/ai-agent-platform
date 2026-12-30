import {useId, useState} from "react";
import type {ChatSource} from "../../types/chat";

interface WebSource {
    url: string;
    domain: string;
    title: string;
    snippet: string;
}

function getWebSources(sources: ChatSource[]): WebSource[] {
    const unique = new Map<string, WebSource>();

    for (const source of sources) {
        if (typeof source?.url !== "string" || !/^https?:\/\//i.test(source.url.trim())) {
            continue;
        }

        try {
            const url = new URL(source.url.trim());
            if (!["http:", "https:"].includes(url.protocol) || !url.hostname || url.username || url.password) {
                continue;
            }
            if (!unique.has(url.href)) {
                unique.set(url.href, {
                    url: url.href,
                    domain: url.hostname,
                    title: typeof source.title === "string" ? source.title.trim() : "",
                    snippet: typeof source.snippet === "string" ? source.snippet.trim() : "",
                });
            }
        } catch {
            // Ignore malformed or unsafe legacy references instead of rendering a link.
        }
    }

    return [...unique.values()];
}

export default function WebSourceCards({sources}: {sources: ChatSource[]}) {
    const listId = useId();
    const [expanded, setExpanded] = useState(false);
    const [copyStatus, setCopyStatus] = useState("");
    const webSources = getWebSources(sources);

    if (webSources.length === 0) {
        return null;
    }

    const visible = expanded ? webSources : webSources.slice(0, 3);

    async function copy(source: WebSource) {
        try {
            await navigator.clipboard.writeText(source.url);
            setCopyStatus(`${source.domain} URL을 복사했습니다.`);
        } catch {
            setCopyStatus("URL을 복사할 수 없습니다. 링크 주소 복사 기능을 이용해 주세요.");
        }
    }

    return (
        <section className="web-sources" aria-label="웹 검색 출처">
            <div className="web-sources-header">
                <span>웹 검색 출처 · {webSources.length}</span>
                <span className="web-sources-note">검색 결과 기준</span>
            </div>
            <ul className="web-sources-list" id={listId}>
                {visible.map(source => (
                    <li className="web-source-card" key={source.url}>
                        <a className="web-source-link" href={source.url} target="_blank" rel="noopener noreferrer">
                            <span className="web-source-domain">
                                <span className="web-source-icon" aria-hidden="true">{source.domain.replace(/^www\./i, "").charAt(0).toUpperCase()}</span>
                                <span className="web-source-domain-name" title={source.domain}>{source.domain}</span>
                                <span className="web-source-external" aria-hidden="true">↗</span>
                            </span>
                            <strong className="web-source-title" title={source.title || source.domain}>{source.title || source.domain}</strong>
                            {source.snippet && <span className="web-source-snippet">{source.snippet}</span>}
                            <span className="web-source-url" title={source.url}>{source.url}</span>
                        </a>
                        <button type="button" className="web-source-copy" onClick={() => void copy(source)} aria-label={`${source.title || source.domain} URL 복사`}>URL 복사</button>
                    </li>
                ))}
            </ul>
            {webSources.length > 3 && (
                <button type="button" className="web-source-toggle" aria-expanded={expanded} aria-controls={listId} onClick={() => setExpanded(value => !value)}>
                    {expanded ? "접기 ↑" : `더보기 · ${webSources.length - 3}개 ↓`}
                </button>
            )}
            <span className="web-source-copy-status" role="status">{copyStatus}</span>
        </section>
    );
}
