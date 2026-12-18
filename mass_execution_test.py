from concurrent.futures import ThreadPoolExecutor
from urllib.request import urlopen
from time import perf_counter
from math import ceil
import json

URL = "http://localhost:8081/api/parts"

with urlopen(f"{URL}?page=0&size=20") as response:
    data = json.load(response)
    total = data["totalElements"]
    pages = data["totalPages"]

def request(i):
    url = f"{URL}?page={i % pages}&size=20"

    start = perf_counter()

    with urlopen(url, timeout=10) as response:
        response.read()

    return (perf_counter() - start) * 1000

with ThreadPoolExecutor(max_workers=20) as executor:
    times = sorted(executor.map(request, range(100)))

p95 = times[ceil(len(times) * 0.95) - 1]

print("Товаров в каталоге:", total)
print("Количество запросов:", len(times))
print("Параллельных пользователей: 20")
print(f"Среднее время: {sum(times) / len(times):.2f} мс")
print(f"Минимальное время: {min(times):.2f} мс")
print(f"Максимальное время: {max(times):.2f} мс")
print(f"p95: {p95:.2f} мс")
print("НФТ-01:", "ВЫПОЛНЕНО" if total >= 1000 and p95 <= 1000 else "НЕ ВЫПОЛНЕНО")