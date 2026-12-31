import type {RuntimeSettings} from "../../types/settings";
import {displayModel, modelId} from "../../types/chatRoomModel";

export default function ChatModelOptions({settings, current, globalId, inheritLabel = "전역 설정 상속"}: {settings: RuntimeSettings | null; current: string; globalId: string; inheritLabel?: string}) {
    const ollama = settings?.installedModels.map(model => modelId("OLLAMA", model)) ?? [];
    const gemini = settings?.geminiModels ?? [];
    const missing = current && !ollama.includes(current) && !gemini.includes(current);
    return (
        <>
            <option value="">{inheritLabel} ({displayModel(globalId)})</option>
            {missing && <option value={current} disabled>{displayModel(current)} (목록 확인 필요)</option>}
            {ollama.length > 0 && <optgroup label="Ollama (로컬)">
                {ollama.map(id => <option key={id} value={id}>{displayModel(id)}{id === current ? " ✓" : ""}</option>)}
            </optgroup>}
            {gemini.length > 0 && <optgroup label="Gemini (외부 API · 비용 발생 가능)">
                {gemini.map(id => <option key={id} value={id}>{displayModel(id)}{id === current ? " ✓" : ""}</option>)}
            </optgroup>}
        </>
    );
}
