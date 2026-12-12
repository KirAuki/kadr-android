"""Самые долгие кадры главного потока в трассе: python frames.py ТРАССА"""
import sys
from perfetto.trace_processor import TraceProcessor
tp = TraceProcessor(trace=sys.argv[1])
q = lambda s: tp.query(s).as_pandas_dataframe()
upid = q("select upid from process where name = 'ru.kadr.mobile.qa'").upid[0]
frames = q(f"""select s.ts, s.dur / 1e6 ms from slice s join thread_track tt on s.track_id = tt.id join thread using(utid)
               where thread.upid = {upid} and thread.is_main_thread and s.name like 'Choreographer#doFrame%' order by s.ts""")
t0 = frames.ts.min()
print('кадров', len(frames), 'медиана', round(frames.ms.median(), 1), 'мс; дольше 16 мс:', int((frames.ms > 16.7).sum()))
for r in frames.sort_values('ms', ascending=False).head(8).itertuples():
    print(f'  {(r.ts - t0) / 1e9:6.2f} с  {r.ms:6.1f} мс')
