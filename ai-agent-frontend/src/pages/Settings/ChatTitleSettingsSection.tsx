import {useEffect, useState} from "react";
import {getChatAutoTitleEnabled, updateChatAutoTitleEnabled} from "../../api/settingsApi";

export default function ChatTitleSettingsSection() {
    const [enabled, setEnabled] = useState<boolean | null>(null);
    const [saving, setSaving] = useState(false);
    const [message, setMessage] = useState("");
    const [error, setError] = useState(false);

    useEffect(() => {
        let active = true;
        getChatAutoTitleEnabled().then(value => {
            if (active) {
                setEnabled(value);
            }
        }).catch(() => {
            if (active) {
                setError(true);
                setMessage("제목 설정을 불러오지 못했습니다.");
            }
        });
        return () => {
            active = false;
        };
    }, []);

    async function change(value: boolean) {
        setSaving(true);
        setMessage("");
        setError(false);
        try {
            setEnabled(await updateChatAutoTitleEnabled(value));
            setMessage("제목 설정을 저장했습니다.");
        } catch {
            setError(true);
            setMessage("제목 설정을 저장하지 못했습니다.");
        } finally {
            setSaving(false);
        }
    }

    return (
        <section className="settings-section">
            <div className="settings-section-heading">
                <div>
                    <h3>Chat Title Auto Generation</h3>
                    <p>새 채팅의 첫 답변 이후 Text Model로 채팅방 제목을 생성합니다.</p>
                </div>
                <label className="settings-memory-toggle">
                    <input
                        type="checkbox"
                        checked={enabled === true}
                        disabled={enabled === null || saving}
                        aria-label="Chat Title Auto Generation"
                        onChange={event => void change(event.target.checked)}
                    />
                    <span className="settings-memory-toggle-track"><span /></span>
                    <strong>{enabled === null ? "..." : enabled ? "ON" : "OFF"}</strong>
                </label>
            </div>
            {message && <div className={`settings-save-message ${error ? "error" : "success"}`}>{message}</div>}
        </section>
    );
}
