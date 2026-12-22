import { useEffect, useRef } from 'react';
import * as echarts from 'echarts/core';
import { LineChart } from 'echarts/charts';
import { AriaComponent, GridComponent, TooltipComponent } from 'echarts/components';
import { CanvasRenderer } from 'echarts/renderers';
import { examDate, gradeLabels, rateText } from '../personalExamHistory';
import type { PersonalExam } from '../personalExamHistory';

echarts.use([LineChart, GridComponent, TooltipComponent, AriaComponent, CanvasRenderer]);

export default function PersonalExamTrendChart({ exams, onSelect }: {
  exams: PersonalExam[]; onSelect: (id: number) => void;
}) {
  const container = useRef<HTMLDivElement>(null);
  const selection = useRef(onSelect);
  selection.current = onSelect;
  useEffect(() => {
    const element = container.current;
    if (!element || !exams.length) return;
    const chart = echarts.init(element, undefined, { renderer: 'canvas' });
    const first = Date.parse(exams[0].submittedAt);
    const last = Date.parse(exams[exams.length - 1].submittedAt);
    const margin = Math.max(60_000, (last - first) * 0.045);
    chart.setOption({
      useUTC: true, animation: false,
      aria: { enabled: true, label: { description: '按日期排列的卷面得分率。下方可选择考试并打开报告。' } },
      grid: { left: 48, right: 16, top: 24, bottom: 34 },
      xAxis: { type: 'time', min: first - margin, max: last + margin,
        axisLabel: { hideOverlap: true, color: '#526173', formatter: (value: number) => examDate(value, true) } },
      yAxis: { type: 'value', min: 0, max: 100, axisLabel: { color: '#526173', formatter: '{value}%' } },
      tooltip: { trigger: 'item', renderMode: 'richText', confine: true, formatter: ({dataIndex}: { dataIndex: number }) => {
        const item = exams[dataIndex];
        return item ? `${item.name}\n${examDate(item.submittedAt)} · ${rateText(item.rate)} · ${gradeLabels[item.status]}` : '';
      } },
      series: [{
        type: 'line', symbolSize: 9, lineStyle: { color: '#e94a16', width: 2.5 },
        data: exams.map(item => ({
          value: [Date.parse(item.submittedAt), item.rate],
          symbol: item.status === 'failed' ? 'diamond' : 'circle',
          itemStyle: { color: item.status === 'passed' ? '#e94a16' : '#758498' },
        })),
      }],
    });
    chart.on('click', event => {
      const item = exams[event.dataIndex];
      if (event.componentType === 'series' && item) selection.current(item.historyId);
    });
    const resize = new ResizeObserver(() => chart.resize());
    resize.observe(element);
    return () => { resize.disconnect(); chart.dispose(); };
  }, [exams]);
  return <>
    <div ref={container} className="personal-exam-trend-chart" role="img" aria-label="同类考试成绩折线图" />
    <label className="personal-exam-filter">查看报告
      <select value="" onChange={event => { if (event.target.value) onSelect(Number(event.target.value)); }}>
        <option value="">选择一场考试</option>
        {[...exams].reverse().map(item => <option key={item.historyId} value={item.historyId}>
          {examDate(item.submittedAt, true)} · {item.name} · {rateText(item.rate)}
        </option>)}
      </select>
    </label>
  </>;
}
