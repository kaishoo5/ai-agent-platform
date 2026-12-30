export function formatSourceTime(millis: number): string {
    const totalSeconds = Math.floor(millis / 1000);
    const hours = Math.floor(totalSeconds / 3600);
    const minutes = Math.floor((totalSeconds % 3600) / 60);
    const seconds = totalSeconds % 60;
    const minuteText = hours > 0 ? minutes.toString().padStart(2, "0") : minutes.toString();
    const time = `${minuteText}:${seconds.toString().padStart(2, "0")}`;
    const fraction = millis % 1000;
    return `${hours > 0 ? `${hours}:` : ""}${time}${fraction ? `.${fraction.toString().padStart(3, "0")}` : ""}`;
}
