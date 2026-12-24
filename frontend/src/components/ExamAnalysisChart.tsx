import { useEffect, useRef, useState } from 'react';
import * as echarts from 'echarts/core';
import type { ComposeOption } from 'echarts/core';
import { BarChart } from 'echarts/charts';
import type { BarSeriesOption } from 'echarts/charts';
import { AriaComponent, DataZoomComponent, GridComponent, TooltipComponent } from 'echarts/components';
import type { AriaComponentOption, DataZoomComponentOption, GridComponentOption, TooltipComponentOption } from 'echarts/components';
import { CanvasRenderer } from 'echarts/renderers';
import { bandText, numberText, percentText, scoreParts, views } from '../examAnalysis';
import type { AnalysisView, ExamAnalysis } from '../examAnalysis';

echarts.use([BarChart, AriaComponent, DataZoomComponent, GridComponent, TooltipComponent, CanvasRenderer]);
type ChartOption = ComposeOption<BarSeriesOption | AriaComponentOption | DataZoomComponentOption | GridComponentOption | TooltipComponentOption>;
const brand = '#e94a16';
const neutral = '#8492a3';
const ink = '#192432';
const muted = '#526173';
const gridColor = '#e1e6ed';

export function ExamAnalysisChart({ data, view, selected, onSelect }: {
  data: ExamAnalysis; view: AnalysisView; selected: number; onSelect: (index: number) => void;
}) {
  const node = useRef<HTMLDivElement>(null);
  const chart = useRef<echarts.EChartsType | null>(null);
  const [compact, setCompact] = useState(false);
  const callback = useRef(onSelect);
  callback.current = onSelect;
  const zoom = useRef<{ view: AnalysisView; start: number; end: number } | null>(null);
  const currentView = useRef(view);
  currentView.current = view;
  useEffect(() => {
    if (!node.current) return;
    const element = node.current;
    const instance = echarts.init(element, undefined, { renderer: 'canvas' });
    chart.current = instance;
    instance.on('click', event => {
      if (event.componentType === 'series') callback.current(event.dataIndex);
    });
    instance.on('datazoom', event => {
      const detail = event as { start?: number; end?: number; batch?: Array<{ start?: number; end?: number }> };
      const range = detail.batch?.[0] ?? detail;
      if (range.start != null && range.end != null) zoom.current = { view: currentView.current, start: range.start, end: range.end };
    });
    const resize = new ResizeObserver(() => {
      instance.resize();
      setCompact(element.clientWidth < 460);
    });
    setCompact(element.clientWidth < 460);
    resize.observe(element);
    return () => { resize.disconnect(); instance.dispose(); chart.current = null; };
  }, []);
  useEffect(() => {
    const instance = chart.current;
    if (!instance) return;
    const option = chartOptions(data, view, selected, compact);
    if (zoom.current?.view === view && Array.isArray(option.dataZoom)) {
      const { start, end } = zoom.current;
      const length = view === 'topics' ? data.topics.length : data.questions.length;
      const position = selected / Math.max(1, length - 1) * 100;
      if (position >= start - 0.1 && position <= end + 0.1) {
        option.dataZoom = option.dataZoom.map(control => ({ ...control, startValue: undefined, endValue: undefined, start, end }));
      } else {
        zoom.current = null;
      }
    }
    instance.setOption(option, { notMerge: true });
  }, [data, view, selected, compact]);
  return <div ref={node} className="analysis-chart" data-testid="analysis-chart" role="img" aria-label={views[view].title} />;
}

function chartOptions(data: ExamAnalysis, view: AnalysisView, selected: number, compact: boolean): ChartOption {
  const horizontal = view === 'topics';
  const bands = view === 'bands';
  const length = horizontal ? data.topics.length : bands ? data.bands.length : data.questions.length;
  const visible = horizontal ? 9 : compact ? 10 : 17;
  const needsZoom = length > visible;
  const categories = horizontal ? data.topics.map(row => row.label) : bands ? data.bands.map(bandText)
    : data.questions.map(row => `Q${row.number}`);
  const label = { color: muted, fontSize: 11, hideOverlap: true };
  const categoryAxis = {
    type: 'category' as const, data: categories, axisLabel: {
      ...label, interval: compact && bands ? 1 : 0, width: horizontal ? compact ? 75 : 110 : undefined, overflow: 'truncate' as const,
    },
    axisLine: { lineStyle: { color: gridColor } }, axisTick: { show: false },
  };
  const valueAxis = {
    type: 'value' as const, min: 0, max: bands ? undefined : 100,
    name: bands ? '人数' : '得分率', nameTextStyle: { color: muted },
    minInterval: bands ? 1 : undefined,
    axisLabel: { ...label, formatter: bands ? '{value}' : '{value}%' }, splitLine: { lineStyle: { color: gridColor } },
  };
  const selectedOpacity = (index: number) => index === selected ? 1 : 0.52;
  let series: BarSeriesOption[];
  if (bands) {
    series = ['未及格', '及格'].map((name, seriesIndex) => ({
      type: 'bar', name, stack: 'band', barMaxWidth: 38,
      data: data.bands.map((row, index) => ({
        value: seriesIndex === 0 ? row.count - row.passed : row.passed,
        itemStyle: { color: seriesIndex === 0 ? neutral : brand, opacity: selectedOpacity(index) },
      })),
    }));
  } else if (view === 'composition') {
    series = scoreParts.map(part => ({
      type: 'bar', name: part.label, stack: 'participants', barMaxWidth: 38,
      data: data.questions.map((row, index) => ({
        value: row.samples ? 100 * row[part.key] / row.samples : null,
        itemStyle: { color: part.color, opacity: index === selected ? 1 : 0.74 },
      })),
    }));
  } else {
    series = [{
      type: 'bar', barMaxWidth: horizontal ? 23 : 38,
      label: {
        show: horizontal || (!compact && !needsZoom), position: horizontal ? 'right' : 'top',
        color: ink, fontSize: 11, formatter: item => percentText(typeof item.value === 'number' ? item.value : null),
      },
      data: (horizontal ? data.topics : data.questions).map((row, index) => ({
        value: row.rate, itemStyle: { color: brand, opacity: selectedOpacity(index), borderRadius: horizontal ? [0, 4, 4, 0] : [4, 4, 0, 0] },
      })),
    }];
  }
  return {
    animationDuration: 0,
    animationDurationUpdate: window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 0 : 170,
    aria: { enabled: true, label: { description: views[view].title + '。可使用右侧选择框查看各项明细。' } },
    grid: { left: horizontal ? compact ? 88 : 122 : 50, right: horizontal ? 47 : 13, top: 31, bottom: needsZoom && !horizontal ? 58 : 37 },
    xAxis: horizontal ? { ...valueAxis, name: '' } : categoryAxis,
    yAxis: horizontal ? { ...categoryAxis, inverse: true } : valueAxis,
    dataZoom: needsZoom ? [{
      type: 'slider', ...(horizontal ? { yAxisIndex: 0, orient: 'vertical', right: 1, width: 13 } :
        { xAxisIndex: 0, orient: 'horizontal', height: 16, bottom: 6 }),
      startValue: Math.max(0, Math.min(selected - Math.floor(visible / 2), length - visible)),
      endValue: Math.min(length - 1, Math.max(0, Math.min(selected - Math.floor(visible / 2), length - visible)) + visible - 1),
      showDetail: false,
    }] : undefined,
    tooltip: {
      trigger: 'axis', renderMode: 'richText', confine: true, axisPointer: { type: 'shadow' },
      formatter: incoming => tooltip(data, view, (Array.isArray(incoming) ? incoming[0] : incoming)?.dataIndex),
    },
    series,
  };
}

function tooltip(data: ExamAnalysis, view: AnalysisView, index: number) {
  if (view === 'bands') {
    const row = data.bands[index];
    return row ? `${bandText(row)} · ${row.count} 人\n及格 ${row.passed} 人 · 未及格 ${row.count - row.passed} 人` : '';
  }
  if (view === 'topics') {
    const row = data.topics[index];
    return row ? `${row.label}\n${percentText(row.rate)} · 实得 ${numberText(row.earned)} / ${numberText(row.possible)} 分` : '';
  }
  const row = data.questions[index];
  if (!row) return '';
  const title = `Q${row.number} · ${row.title}`;
  if (view === 'composition') return `${title}\n0 分 ${row.zero} 人 · 部分 ${row.partial} 人 · 满分 ${row.full} 人`;
  return `${title}\n平均 ${numberText(row.average)} / ${numberText(row.maximum)} 分 · 有效 ${row.samples} 人`;
}
