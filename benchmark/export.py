"""Export validated repetitions in the exact row order of Performance_Results.xlsx."""
from pathlib import Path
import csv
import json
import sys
import statistics
import math

METRICS = [
    ("01","Холодный запуск","мс"), ("01","Каталог из Room","мс"),
    ("02","Тёплый запуск","мс"), ("02","Горячий запуск","мс"),
    ("03","Первое сохранение 50 рецептов","мс"), ("03","Первая фотография","мс"),
    ("03","Запросы JSON","шт."), ("04","Задержанные кадры вниз","%"),
    ("04","P95 этапов CPU кадра","мс"), ("04","PSS после прокрутки","МиБ"),
    ("04","CPU процесса при прокрутке","мс"), ("05","Задержанные кадры вверх","%"),
    ("05","Обратные запросы фото","шт."), ("05","Тела ответов с фото","КиБ"),
    ("06","Медиана открытия 10 карточек","мс"), ("06","PSS после карточек","МиБ"),
    ("07","Поиск pizza","мс"), ("08","Повторная синхронизация","мс"),
    ("08","Удалено и вставлено строк","шт."), ("09","В избранное","мс"),
    ("09","Дневник","мс"), ("10","Каталог при сбое соединения","мс")
]

def frame_p95(folder):
    durations=[]
    count=None
    for line in (folder/"events.txt").read_text().splitlines():
        fields=line.split()
        if fields[1:3]==["begin","down"]:
            durations=[]
            count=None
        elif fields[1:3]==["samples","down"]:
            durations.extend(int(row.split(",")[5]) for row in fields[3].split(";"))
        elif fields[1:3]==["frames","down"]:
            count=int(fields[3])
    if not durations or len(durations)!=count or min(durations)<0:
        raise ValueError("Invalid frame samples")
    return sorted(durations)[math.ceil(len(durations)*0.95)-1]/1e6

def export(folders, target):
    series=[]
    reference=None
    for folder in folders:
        meta=json.loads((folder/"environment.json").read_text())
        if reference is not None and meta!=reference:
            raise ValueError("Different environments or versions")
        reference=meta
        values=json.loads((folder/"complete.json").read_text())
        if "8" in values:
            values["9"]=frame_p95(folder)
        series.append(values)
    with target.open("w",encoding="utf-8-sig",newline="") as out:
        writer=csv.writer(out,delimiter=";")
        writer.writerow(["Код","Показатель","Единица"]+[f"№ {i+1}" for i in range(len(series))]+["Медиана"])
        for i,row in enumerate(METRICS,1):
            values=[v.get(str(i)) for v in series]
            median=statistics.median(values) if None not in values else None
            writer.writerow([*row,*["" if x is None else str(round(x,3)).replace(".",",") for x in values+[median]]])

if __name__=="__main__":
    if len(sys.argv)<3:
        sys.exit("python3 benchmark/export.py OUTPUT.csv RUN_DIR [RUN_DIR ...]")
    export([Path(p) for p in sys.argv[2:]],Path(sys.argv[1]))
