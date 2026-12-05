import { type FormEvent, useState } from "react";
import { Link } from "react-router-dom";
import { api } from "../api/api";
import { searchByVehicle, type PartFinderResult } from "../api/partFinderApi";
import "./VinFinder.css";

export default function VinPage() {
    const [vehicle, setVehicle] = useState("");
    const [selectedModificationId, setSelectedModificationId] = useState<number | null>(null);
    const [part, setPart] = useState("");
    const [result, setResult] = useState<PartFinderResult | null>(null);
    const [loading, setLoading] = useState(false);
    const [error, setError] = useState("");
    const [ocrBusy, setOcrBusy] = useState(false);
    const [recognized, setRecognized] = useState("");

    async function uploadPhoto(file: File | undefined) {
        if (!file) return;
        if (!(["image/jpeg", "image/png"].includes(file.type)) || file.size > 5 * 1024 * 1024) {
            setError("Нужна фотография JPG или PNG до 5 МБ.");
            return;
        }
        setOcrBusy(true);
        setError("");
        setRecognized("");
        const data = new FormData();
        data.append("file", file);
        try {
            const response = await api.post<{vin: string; message: string}>("/part-finder/ocr", data);
            setVehicle(response.data.vin);
            setSelectedModificationId(null);
            setRecognized(`${response.data.message}: ${response.data.vin}`);
        } catch {
            setError("Не удалось распознать VIN через PaddleOCR. Проверьте настройки OCR или введите номер вручную.");
        } finally {
            setOcrBusy(false);
        }
    }

    async function search(modificationId: number | null = selectedModificationId, vehicleLabel?: string) {
        if (!vehicle.trim()) {
            setError("Введите автомобиль или VIN.");
            return;
        }
        setLoading(true);
        setError("");
        if (modificationId === null) setResult(null);
        try {
            const answer = await searchByVehicle((vehicleLabel ?? vehicle).trim(), part.trim(), modificationId);
            setResult(answer);
            setSelectedModificationId(answer.selectedModificationId ?? null);
            if (answer.status === "INVALID" || answer.status === "FAPI_ERROR") {
                setError(answer.message);
            }
        } catch (cause: unknown) {
            const message = (
                typeof cause === "object" && cause !== null &&
                "response" in cause && typeof cause.response === "object" &&
                cause.response !== null && "data" in cause.response &&
                typeof cause.response.data === "object" && cause.response.data !== null &&
                "message" in cause.response.data && typeof cause.response.data.message === "string"
            ) ? cause.response.data.message : "Не удалось выполнить поиск. Проверьте соединение с сервером.";
            setError(message);
        } finally {
            setLoading(false);
        }
    }

    async function onSubmit(event: FormEvent<HTMLFormElement>) {
        event.preventDefault();
        await search();
    }

    return (
        <div className="finder-page">
            <h1>Подбор запчастей по автомобилю или VIN</h1>
            <p className="finder-lead">Укажите автомобиль или VIN: сначала покажем доступные товары AutoPartsStore, уточните модификацию, и проверим применяемость ваших товаров через FAPI.</p>
            <div className="finder-photo">
                <label htmlFor="vin-photo">Фото СТС или выбитого VIN (экспериментальное распознавание)</label>
                <input id="vin-photo" type="file" accept="image/jpeg,image/png" disabled={ocrBusy}
                    onChange={event => { void uploadPhoto(event.target.files?.[0]); event.target.value = ""; }} />
                {ocrBusy && <p>Распознаём номер…</p>}
                {recognized && <p className="finder-recognized">{recognized}</p>}
                <small>Фотография не сохраняется. После распознавания обязательно сверьте VIN с документом.</small>
            </div>
            <form className="finder-form" onSubmit={onSubmit}>
                <label htmlFor="vehicle-input">Марка, модель, год, двигатель или VIN</label>
                <input
                    id="vehicle-input"
                    value={vehicle}
                    onChange={event => { setVehicle(event.target.value); setSelectedModificationId(null); setResult(null); }}
                    placeholder="Volvo XC90 2008 D5 или VIN из 17 символов"
                    maxLength={160}
                    required
                />
                <label htmlFor="part-input">Название запчасти (необязательно)</label>
                <input
                    id="part-input"
                    value={part}
                    onChange={event => { setPart(event.target.value); setResult(null); }}
                    placeholder="Оставьте пустым, чтобы проверить весь ассортимент магазина"
                    maxLength={160}
                />
                <button type="submit" disabled={loading}>
                    {loading ? "Ищем в магазине…" : (part.trim() ? "Найти запчасти" : "Показать все запчасти")}
                </button>
            </form>
            {error && <p className="finder-error" role="alert">{error}</p>}
            {result && <section aria-live="polite" className="finder-result">
                {result.vehicle && <h2>{result.vehicle}</h2>}
                <p>{result.message}</p>
                {result.status === "CHOOSE_MODIFICATION" && <>
                    <h3>Уточните модификацию двигателя</h3>
                    <div className="finder-modifications">
                        {result.modifications.map(choice => (
                            <button type="button" key={choice.id}
                                disabled={loading} onClick={() => { setVehicle(choice.title); void search(choice.id, choice.title); }}>
                                {choice.title}
                            </button>
                        ))}
                    </div>
                </>}
                {result.status === "FOUND" && <>
                    <p><strong>Товаров в магазине:</strong> {result.parts.length}</p>
                    <div className="finder-grid">
                        {result.parts.map(item => (
                            <article className="finder-item" key={item.localPartId}>
                                <span className="finder-label">Товар AutoPartsStore</span>
                                <h3>{item.title}</h3>
                                <p><strong>Артикул:</strong> {item.brand} · {item.number}</p>
                                <p className="finder-price">{Number(item.price).toLocaleString("ru-RU")} ₽</p>
                                <p className={item.stockQuantity > 0 ? "finder-stock" : "finder-out-of-stock"}>
                                    {item.stockQuantity > 0 ? `На складе: ${item.stockQuantity} шт.` : "Нет в наличии"}
                                </p>
                                <div className="finder-links">
                                    <Link className="finder-local" to={`/parts/${item.localPartId}`}>Открыть карточку товара</Link>
                                </div>
                            </article>
                        ))}
                    </div>
                </>}
            </section>}
            <p className="finder-note">Применяемость товаров проверяется через FAPI по производителю и артикулу. Заводские штрихкоды используются для идентификации этих артикулов. При недоступном API возможен только явно обозначенный демонстрационный сценарий Volvo. Подбор относится к модификации, а не к точной комплектации по VIN.</p>
        </div>
    );
}
