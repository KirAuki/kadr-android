"""Холодные запуски «Кадра» на эмуляторе с трассой Perfetto на каждый запуск.

Запуск: perf-venv/Scripts/python.exe measure.py SERIAL ПАПКА [ЧИСЛО_ЗАПУСКОВ]
Пакет ru.kadr.mobile.qa должен быть установлен и уже пройти приветствие (демо-профиль).
Для каждого запуска: am force-stop, пауза 3 с, старт трассы, am start -W (TTID), событие Fully drawn (TTFD),
процессорное время процесса за первые 5 с (/proc/PID/stat), PSS через 10 с (dumpsys meminfo).
Из трассы: пик размера кучи ART, пик анонимной RSS, число и длительность сборок мусора, освобождённые байты,
процессорное время потоков. Результат: runs.csv и run-N.perfetto-trace в ПАПКЕ.
"""
import csv, os, re, subprocess, sys, time
from pathlib import Path
from statistics import median

HERE = Path(__file__).parent
ADB = Path(os.environ['LOCALAPPDATA']) / 'Android/Sdk/platform-tools/adb.exe'
PKG = 'ru.kadr.mobile.qa'
COMPONENT = PKG + '/ru.kadr.mobile.MainActivity'
REMOTE = '/data/misc/perfetto-traces/kadr-run.perfetto-trace'


def adb(serial, *args, timeout=60):
    return subprocess.run([str(ADB), '-s', serial, *args], capture_output=True, timeout=timeout,
                          encoding='utf-8', errors='replace').stdout.strip()


def millis(s):
    m = re.fullmatch(r'\+(?:(\d+)s)?(?:(\d+)ms)?', s)
    return int(m[1] or 0) * 1000 + int(m[2] or 0)


def trace_metrics(path):
    from perfetto.trace_processor import TraceProcessor
    tp = TraceProcessor(trace=str(path))
    q = lambda s: tp.query(s).as_pandas_dataframe()
    upid = q(f"select upid from process where name = '{PKG}' order by start_ts desc limit 1").upid[0]
    counters = q(f"""select t.name, max(c.value) peak, sum(c.value) total from counter c
                     join process_counter_track t on c.track_id = t.id where t.upid = {upid} group by t.name""")
    value = lambda name, col='peak': float(counters.loc[counters.name == name, col].iloc[0]) if (counters.name == name).any() else 0.0
    gc = q(f"""select count(*) n, coalesce(sum(s.dur), 0) / 1e6 ms from slice s join thread_track tt on s.track_id = tt.id
               join thread using(utid) where thread.upid = {upid} and s.depth = 0 and s.name like '%GC%'""")
    threads = q(f"""select thread.name, sum(dur) / 1e6 ms from sched join thread using(utid)
                    where thread.upid = {upid} group by thread.name order by ms desc""")
    tp.close()
    return {
        'heap_peak_mb': round(value('Heap size (KB)') / 1024, 1),
        'rss_anon_peak_mb': round(value('mem.rss.anon') / 2**20, 1),
        'gc_count': int(gc.n[0]), 'gc_ms': round(float(gc.ms[0]), 1),
        'freed_mb': round(value('freed_bytes', 'total') / 2**20, 1),
        'threads': {r.name: round(r.ms, 1) for r in threads.itertuples()},
    }


def main():
    serial, out = sys.argv[1], Path(sys.argv[2])
    runs = int(sys.argv[3]) if len(sys.argv) > 3 else 10
    out.mkdir(parents=True, exist_ok=True)
    config = (HERE / 'trace-config.pbtxt').read_bytes()
    hz = int(adb(serial, 'shell', 'getconf', 'CLK_TCK'))
    fields = ['run', 'ttid_ms', 'ttfd_ms', 'cpu5s_ms', 'pss10s_mb', 'java10s_mb', 'heap_peak_mb', 'rss_anon_peak_mb',
              'gc_count', 'gc_ms', 'freed_mb', 'loader_cpu_ms', 'main_cpu_ms']
    rows = []
    with (out / 'runs.csv').open('w', encoding='utf-8', newline='') as f:
        writer = csv.DictWriter(f, fieldnames=fields)
        writer.writeheader()
        for run in range(runs):
            adb(serial, 'shell', 'am', 'force-stop', PKG)
            time.sleep(3)
            adb(serial, 'logcat', '-c')
            subprocess.run([str(ADB), '-s', serial, 'shell', 'perfetto', '--txt', '-c', '-', '-o', REMOTE,
                            '--background-wait'], input=config, capture_output=True, timeout=60, check=True)
            start = time.monotonic()
            result = adb(serial, 'shell', 'am', 'start', '-W', '-n', COMPONENT)
            ttid = int(re.search(r'TotalTime:\s*(\d+)', result)[1])
            time.sleep(max(0, 5 - (time.monotonic() - start)))
            pid = adb(serial, 'shell', 'pidof', PKG)
            stat = adb(serial, 'shell', 'cat', f'/proc/{pid}/stat').rsplit(')', 1)[1].split()
            cpu = round(1000 * (int(stat[11]) + int(stat[12])) / hz)
            time.sleep(max(0, 10.5 - (time.monotonic() - start)))
            memory = adb(serial, 'shell', 'dumpsys', 'meminfo', '-s', PKG)
            pss = int(re.search(r'TOTAL PSS:\s*([\d,]+)', memory)[1].replace(',', ''))
            java = int(re.search(r'Java Heap:\s*(\d+)', memory)[1])
            logs = adb(serial, 'logcat', '-d', '-s', 'ActivityTaskManager:I')
            drawn = [l for l in logs.splitlines() if f'Fully drawn {COMPONENT}:' in l]
            ttfd = millis(drawn[-1].split()[-1]) if drawn else -1
            time.sleep(1)
            trace = out / f'run-{run}.perfetto-trace'
            adb(serial, 'pull', REMOTE, str(trace))
            m = trace_metrics(trace)
            main_cpu = m['threads'].get(PKG[-15:], m['threads'].get('.kadr.mobile.qa', 0))
            loader = max((v for k, v in m['threads'].items() if k.startswith('pool-')), default=0)
            row = dict(run=run, ttid_ms=ttid, ttfd_ms=ttfd, cpu5s_ms=cpu, pss10s_mb=round(pss / 1024, 1),
                       java10s_mb=round(java / 1024, 1), heap_peak_mb=m['heap_peak_mb'],
                       rss_anon_peak_mb=m['rss_anon_peak_mb'], gc_count=m['gc_count'], gc_ms=m['gc_ms'],
                       freed_mb=m['freed_mb'], loader_cpu_ms=loader, main_cpu_ms=main_cpu)
            rows.append(row)
            writer.writerow(row)
            f.flush()
            (out / f'run-{run}.txt').write_text('\n'.join(drawn) + '\n' + memory + '\n' + repr(m['threads']) + '\n',
                                                encoding='utf-8')
            print(row, flush=True)
    print('Медианы:', {k: median(r[k] for r in rows) for k in fields[1:]}, flush=True)


if __name__ == '__main__':
    main()
