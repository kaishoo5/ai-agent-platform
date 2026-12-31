import assert from "node:assert/strict";
import test from "node:test";
import {slashQuery, substituteVariables, templateVariables} from "../src/components/chat/promptTemplateUtils.ts";

test("standalone slash commands, Korean and English names", () => {
    assert.equal(slashQuery("/"), "");
    assert.equal(slashQuery("/회의록 정리"), "회의록 정리");
    assert.equal(slashQuery("/code review"), "code review");
    for (const text of ["https://example.com", "C:/folder/file", "/tmp/file", "/script.js",
        "/regex/", "const path = /", "text /회의록", "/회의록\n", "code\n/회의록"]) {
        assert.equal(slashQuery(text), null, text);
    }
});

test("variables deduplicate and substitute literal values exactly once", () => {
    const text = "{{주제}} {{요약시간}} {{주제}} {{출력형식}}";
    assert.deepEqual(templateVariables(text), ["주제", "요약시간", "출력형식"]);
    assert.equal(substituteVariables(text, new Map([
        ["주제", "$& {{요약시간}}"], ["요약시간", "5"], ["출력형식", "<script>text</script>"],
    ])), "$& {{요약시간}} 5 $& {{요약시간}} <script>text</script>");
    assert.deepEqual(templateVariables("{{}} {{ }} {{a+b}}"), []);
    assert.equal(substituteVariables("{{주제}}", new Map()), "{{주제}}");
});
