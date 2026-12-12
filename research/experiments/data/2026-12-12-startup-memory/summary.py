"""Сводка двух серий и рисунки для отчёта: python summary.py (из perf-venv).
Пишет summary.csv и «Рисунки/*.png»."""
import csv
from pathlib import Path
from statistics import median
import matplotlib
matplotlib.use('Agg')
import matplotlib.pyplot as plt
from perfetto.trace_processor import TraceProcessor

HERE = Path(__file__).parent
SERIES = {'до': HERE / 'До оптимизации', 'после': HERE / 'После оптимизации'}
COLORS = {'до': '#257de0', 'после': '#f47230'}       # категориальные слоты 1 и 2 (проверенная пара)
TEXT, MUTED, GRID = '#191919', '#666666', '#e6e6e6'
plt.rcParams.update({'font.family': 'Times New Roman', 'font.size': 12, 'axes.edgecolor': MUTED,
                     'axes.labelcolor': TEXT, 'xtick.color': MUTED, 'ytick.color': MUTED})
OUT = HERE / 'Рисунки'
OUT.mkdir(exist_ok=True)

rows = {k: list(csv.DictReader((p / 'runs.csv').open(encoding='utf-8'))) for k, p in SERIES.items()}
metrics = ['ttid_ms', 'ttfd_ms', 'cpu5s_ms', 'loader_cpu_ms', 'main_cpu_ms', 'heap_peak_mb', 'rss_anon_peak_mb',
           'freed_mb', 'gc_count', 'gc_ms', 'java10s_mb', 'pss10s_mb']
with (HERE / 'summary.csv').open('w', encoding='utf-8', newline='') as f:
    w = csv.writer(f)
    w.writerow(['metric', 'before_median', 'before_min', 'before_max', 'after_median', 'after_min', 'after_max', 'change_pct'])
    for m in metrics:
        b = [float(r[m]) for r in rows['до']]
        a = [float(r[m]) for r in rows['после']]
        w.writerow([m, median(b), min(b), max(b), median(a), min(a), max(a), round(100 * (median(a) / median(b) - 1), 1)])
        print(f'{m:18} {median(b):8.1f} [{min(b):.1f}–{max(b):.1f}]  →  {median(a):8.1f} [{min(a):.1f}–{max(a):.1f}]  '
              f'{100 * (median(a) / median(b) - 1):+.1f} %')

# Рисунок: четыре показателя, у каждого своя шкала (малые множества вместо двойной оси).
panels = [('heap_peak_mb', 'Пик Java-кучи, МБ'), ('freed_mb', 'Собрано мусора, МБ'),
          ('loader_cpu_ms', 'CPU потока загрузки, мс'), ('ttfd_ms', 'До готовой подборки, мс')]
fig, axes = plt.subplots(1, 4, figsize=(11, 3.4))
for ax, (m, title) in zip(axes, panels):
    vals = [median(float(r[m]) for r in rows[k]) for k in SERIES]
    lows = [min(float(r[m]) for r in rows[k]) for k in SERIES]
    highs = [max(float(r[m]) for r in rows[k]) for k in SERIES]
    bars = ax.bar([0, 1], vals, width=0.6, color=[COLORS[k] for k in SERIES], edgecolor='white', linewidth=2)
    ax.errorbar([0, 1], vals, yerr=[[v - l for v, l in zip(vals, lows)], [h - v for v, h in zip(vals, highs)]],
                fmt='none', ecolor=MUTED, elinewidth=1, capsize=4)
    for x, v, h in zip([0, 1], vals, highs):
        ax.text(x, h * 1.02, f'{v:.0f}', ha='center', va='bottom', color=TEXT)
    ax.set_xticks([0, 1], ['До', 'После'])
    ax.set_title(title, fontsize=12, color=TEXT)
    ax.set_ylim(0, max(highs) * 1.2)
    ax.grid(axis='y', color=GRID); ax.set_axisbelow(True)
    for s in ('top', 'right'): ax.spines[s].set_visible(False)
fig.tight_layout()
fig.savefig(OUT / 'Сравнение показателей.png', dpi=200)

# Рисунок: размер Java-кучи первые 10 с запуска, медианный по TTFD запуск каждой серии.
def heap_curve(trace):
    tp = TraceProcessor(trace=str(trace))
    q = lambda s: tp.query(s).as_pandas_dataframe()
    upid = q("select upid, start_ts from process where name = 'ru.kadr.mobile.qa' order by start_ts desc limit 1")
    start = q(f"select min(ts) t from thread join thread_track tt using(utid) join slice s on s.track_id = tt.id "
              f"where thread.upid = {upid.upid[0]}").t[0]
    df = q(f"""select c.ts, c.value from counter c join process_counter_track t on c.track_id = t.id
               where t.upid = {upid.upid[0]} and t.name = 'Heap size (KB)' order by c.ts""")
    tp.close()
    return (df.ts - start) / 1e9, df.value / 1024

fig, ax = plt.subplots(figsize=(8, 3.6))
for k, p in SERIES.items():
    r = sorted(rows[k], key=lambda r: float(r['ttfd_ms']))[len(rows[k]) // 2]
    t, v = heap_curve(p / f"run-{r['run']}.perfetto-trace")
    keep = t <= 10
    ax.step(t[keep], v[keep], where='post', color=COLORS[k], linewidth=2)
    peak = v[keep].max()
    ax.text(1.3, peak + 3, f'{k.capitalize()} оптимизации: пик {peak:.0f} МБ', color=TEXT, va='bottom')
ax.axhline(192, color=MUTED, linewidth=1, linestyle='--')
ax.text(9.9, 192 - 4, 'предел кучи приложения 192 МБ', color=MUTED, ha='right', va='top')
ax.set_xlabel('Время от первого события процесса, с'); ax.set_ylabel('Размер Java-кучи, МБ')
ax.set_xlim(0, 10); ax.set_ylim(0, 210)
ax.grid(color=GRID); ax.set_axisbelow(True)
for s in ('top', 'right'): ax.spines[s].set_visible(False)
fig.tight_layout()
fig.savefig(OUT / 'Java-куча при запуске.png', dpi=200)
print('рисунки:', [p.name for p in OUT.iterdir()])
