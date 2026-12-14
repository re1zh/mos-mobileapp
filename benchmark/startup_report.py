"""Summarize one chronological, alternating series of B3/B4 launch runs."""
import argparse
import csv
import json
from pathlib import Path
from statistics import median


def read(folder, name):
    return json.loads((folder / (name + ".json")).read_text())


def required(condition, reason):
    if not condition:
        raise ValueError(reason)


def parse(folder):
    result = read(folder, "complete")
    startup = read(folder, "startup")
    events = {}
    phase = None
    for line in (folder / "events.txt").read_text().splitlines():
        parts = line.split()
        if len(parts) < 2 or not parts[0].isdigit():
            continue
        if parts[1] == "create":
            phase = parts[2]
            required(phase not in events, f"{folder}: repeated Activity creation")
            events[phase] = {}
        if phase:
            events[phase].setdefault(parts[1], (int(parts[0]), parts[2:]))
    for mode in ("seed", "finish", "warm"):
        required(events[mode]["workers"][1] == ["1"], f"{folder}: periodic work count")
    cached = events["finish"]
    required(cached["flow"][1] == ["50"], f"{folder}: wrong cache size")
    required(result["7"] == 5, f"{folder}: wrong number of API requests")
    return {
        "S2 · Карточка из заполненного каталога": result["2"],
        "S2 · Холодный запуск": result["1"],
        "S2 · Первая фотография": startup["cached_photo_ms"],
        "S2 · После super.onCreate до конца onCreate": (cached["created"][0] - cached["create"][0])/1e6,
        "S2 · От create до первой выдачи Room": (cached["flow"][0] - cached["create"][0])/1e6,
        "S2 · Постановка работы в главном потоке":
            float(cached["schedule"][1][0]) if cached["schedule"][1][1] == "main" else 0,
        "S2 · Построение объекта Room": float(cached["roomBuild"][1][0]),
        "S1 · Запуск без данных": startup["clean_ms"],
        "S1 · Первая карточка": startup["clean_card_ms"],
        "S1 · Первая фотография": result["6"],
        "S1 · Начальная синхронизация": result["5"],
        "S3 · Тёплый запуск": result["3"],
        "S4 · Горячий запуск": result["4"],
    }


def collect(folders):
    required(len(folders) % 2 == 0 and len(set(folders)) == len(folders), "Incomplete or repeated pairs")
    versions = [read(f, "environment") for f in folders[:2]]
    required(versions[0]["commit"] != versions[1]["commit"], "Identical revisions")
    for key in ("device", "fixtures", "serial"):
        required(versions[0][key] == versions[1][key], f"Different {key}")
    pairs = []
    for i, folder in enumerate(folders):
        env = read(folder, "environment")
        required(env["startup"] and not any(env.get(k) for k in ("trace","strict","verify"))
                 and env["selected"] == ["launch"], f"{folder}: diagnostic or different mode")
        index = (i % 2) ^ ((i // 2) % 2)
        required(env == versions[index], f"{folder}: wrong order or environment")
        if i % 2 == 0:
            pairs.append([None, None])
        pairs[-1][index] = (folder.name, parse(folder))
    return pairs


def fmt(value):
    return f"{value:.3f}".replace(".", ",")


def export(pairs, prefix):
    with open(str(prefix)+"_runs.csv", "w", newline="", encoding="utf-8-sig") as raw, \
         open(str(prefix)+".csv", "w", newline="", encoding="utf-8-sig") as summary:
        runs = csv.writer(raw, delimiter=";")
        totals = csv.writer(summary, delimiter=";")
        runs.writerow(["Пара", "Порядок", "Показатель, мс", "B3", "B4", "B3 − B4", "Запуск B3", "Запуск B4"])
        totals.writerow(["Показатель, мс", "B3 мин", "B3 медиана", "B3 макс", "B4 мин", "B4 медиана",
                         "B4 макс", "Разница медиан, мс", "Снижение, %", "B4 быстрее", "Пар"])
        for metric in pairs[0][0][1]:
            a, b = [], []
            for i, ((fa, va), (fb, vb)) in enumerate(pairs):
                x, y = va[metric], vb[metric]
                a.append(x)
                b.append(y)
                runs.writerow([i+1, "B4/B3" if i%2 else "B3/B4", metric, fmt(x), fmt(y), fmt(x-y), fa, fb])
            diff = median(a)-median(b)
            totals.writerow([metric, *[fmt(f(v)) for v in (a,b) for f in (min,median,max)], fmt(diff),
                             fmt(100*diff/median(a)) if median(a) else "",
                             sum(x>y for x,y in zip(a,b)), len(a)])


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("prefix", type=Path)
    parser.add_argument("folders", type=Path, nargs="+")
    args = parser.parse_args()
    export(collect(sorted(args.folders)), args.prefix)
