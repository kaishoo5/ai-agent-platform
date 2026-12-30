package com.agent.aiagent.domain.chat.service;

import java.util.List;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Validates a local name reference immediately preceding the preset marker,
 * independently of the model's proposed tool arguments. This is not an
 * interpretation of the requested scene, count, duration or other parameters.
 */
final class VideoPresetReference {

    private static final Pattern QUOTED = Pattern.compile(
            "^(?:\"[^\"]+\"|'[^']+'|“[^”]+”|‘[^’]+’)$"
    );

    // A source phrase and a completed connective clause are context, not a name.
    // Do not split ordinary multi-word names or remove whitespace within them.
    private static final Pattern SOURCE = Pattern.compile(
            "^(?:이|해당|첨부한|첨부된|위의)\\s*(?:영상|동영상|파일)(?:에서|으로|로|을|를|은|는)?\\s+"
    );

    private static final Pattern CLAUSE_END = Pattern.compile(
            "\\S+(?:아서|어서|해서|하여)\\s+"
    );

    private VideoPresetReference() {
    }

    static String resolve(String rawName, Supplier<List<String>> savedNames) {
        String literal = normalize(rawName);
        if (QUOTED.matcher(literal).matches()) {
            return normalize(literal.substring(1, literal.length() - 1));
        }

        String sourceScoped = withoutSource(literal);
        String reference = sourceScoped;
        // Only a confirmed source scope licenses skipping a preceding scene
        // selection clause. Without it, preserve the literal multi-word name.
        if (!sourceScoped.equals(literal) && !QUOTED.matcher(sourceScoped).matches()) {
            Matcher clause = CLAUSE_END.matcher(sourceScoped);
            int lastBoundary = 0;
            while (clause.find()) {
                lastBoundary = clause.end();
            }
            if (lastBoundary > 0) {
                reference = normalize(sourceScoped.substring(lastBoundary));
            }
        }

        if (VideoPresetIntent.namesEqual(literal, reference)) {
            return literal;
        }

        // Consult the real catalog only when a contextual prefix was removed.
        // Never select a shorter suffix merely because that suffix is saved:
        // e.g. "따뜻한 드라마" is distinct from "드라마".
        // A stored full literal conflicting with the scoped reference is
        // ambiguous and requires explicit quotation/clarification.
        List<String> names = savedNames.get();
        String scopedReference = unquote(reference);
        List<String> matches = names == null ? List.of() : names.stream()
                .filter(name -> VideoPresetIntent.namesEqual(name, scopedReference)
                        || VideoPresetIntent.namesEqual(name, literal)
                        || VideoPresetIntent.namesEqual(name, sourceScoped))
                .distinct()
                .toList();

        if (matches.size() > 1 || (matches.size() == 1
                && !VideoPresetIntent.namesEqual(matches.getFirst(), scopedReference))) {
            return null;
        }

        // Preserve the mentioned spelling even when the catalog's case differs.
        // An absent exact name is sent to the existing requireByName validation
        // to return the real not-found error and available names.
        return scopedReference;
    }

    static String withoutSource(String value) {
        Matcher source = SOURCE.matcher(value);
        return source.find() ? value.substring(source.end()) : value;
    }

    static boolean isQuotedReference(String value) {
        return QUOTED.matcher(withoutSource(normalize(value))).matches();
    }

    private static String unquote(String value) {
        return QUOTED.matcher(value).matches()
                ? normalize(value.substring(1, value.length() - 1))
                : value;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.replaceAll("(?U)^[\\s\\uFEFF]+|[\\s\\uFEFF]+$", "");
    }
}
