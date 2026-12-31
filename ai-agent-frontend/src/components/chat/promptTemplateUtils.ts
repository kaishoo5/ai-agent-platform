// Only a standalone command is eligible. URLs, multiline code and paths with
// additional separators are ordinary input, not commands.
export function slashQuery(input: string): string | null {
    const match = /^\/([\p{L}\p{N}_ -]{0,100})(?![\s\S])/u.exec(input);
    return match ? match[1] : null;
}

const variablePattern = /\{\{([\p{L}\p{N}_ -]+)\}\}/gu;

export function templateVariables(content: string): string[] {
    return [...new Set([...content.matchAll(variablePattern)].map((match) => match[1].trim()).filter(Boolean))];
}

export function substituteVariables(content: string, values: ReadonlyMap<string, string>): string {
    // A replacement callback keeps dollar signs and curly braces literal.
    return content.replace(variablePattern, (original, key: string) => values.get(key.trim()) ?? original);
}
