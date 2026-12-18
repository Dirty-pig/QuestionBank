import { useEffect, useRef, useState } from 'react';
import * as echarts from 'echarts/core';
import { PieChart } from 'echarts/charts';
import { TooltipComponent } from 'echarts/components';
import { CanvasRenderer } from 'echarts/renderers';
import type { PracticeGroup, UserCenterPayload } from '../types';
import './PracticeOverview.css';

echarts.use([PieChart, TooltipComponent, CanvasRenderer]);

const labels = ['未练习', '练习 1 次', '练习 2 次', '3 次及以上'];
const colors = ['#dce3eb', '#5792de', '#17a49b', '#e94a16'];
const values = (g: PracticeGroup) => [g.total - g.once - g.twice - g.more, g.once, g.twice, g.more];
const fmt = (n: number) => n.toLocaleString('zh-CN');
const petals = ['#ee6536', '#f49a56', '#efba60', '#82c8ae', '#35afa5', '#258c98', '#497db2',
  '#7296d9', '#9392d3', '#b58ac4', '#d17b9f', '#e17c75', '#cb724b', '#ba945d', '#739ca3'];

function Rose({ rows, selected, choose, stage }: {
  rows: PracticeGroup[]; selected: number; choose: (index: number) => void; stage: boolean;
}) {
  const element = useRef<HTMLDivElement>(null);
  const [byAttempts, setByAttempts] = useState(false);
  const metric = byAttempts ? 'attempts' : 'total';
  const hasValues = rows.some(row => row[metric] > 0);
  useEffect(() => {
    const target = element.current;
    if (!target) return;
    const chart = echarts.init(target);
    const items = rows.map((group, index) => ({group, index})).filter(item => item.group[metric] > 0);
    const render = () => {
      const compact = target.clientWidth < 480;

      const phone = target.clientWidth < 360;
      chart.resize();
      chart.setOption({
        animation: false,
        tooltip: { trigger: 'item', confine: true, renderMode: 'richText',
          formatter: ({dataIndex}: {dataIndex: number}) => {
            const g = items[dataIndex].group;
            return [g.name + ' · ' + g.total + ' 题 · ' + g.attempts + ' 次', ...values(g).map((n,i) => labels[i] + '   ' + n + ' 题')].join('\n');
          } },
        series: [{ type: 'pie', roseType: 'area', radius: compact ? ['19%', '62%'] : ['20%', '80%'],
          center: ['50%', '50%'], padAngle: 1.7, startAngle: 90,
          itemStyle: { borderRadius: 4 },
          label: { show: items.length <= 22, color: '#455265', fontSize: compact ? 10 : 13,
            alignTo: compact ? 'edge' : 'none', edgeDistance: 2, distanceToLabelLine: compact ? 2 : 5,
            formatter: ({dataIndex}: {dataIndex:number}) => {
              const g = items[dataIndex].group;
              const limit = phone ? 4 : compact ? 6 : 10;
              return g.name.length > limit ? g.name.slice(0, limit - 1) + '…' : g.name;
            } },
          labelLine: { length: compact ? 4 : 10, length2: compact ? 3 : 9, smooth: 0.18 },
          labelLayout: { hideOverlap: true }, emphasis: { scaleSize: 5 },
          data: items.map(({group, index}, i) => ({
            // Equal angles with square-root scaling keep small groups selectable.
            name: group.name, value: Math.sqrt(group[metric]),
            itemStyle: { color: petals[Math.floor(i * petals.length / items.length) % petals.length],
              opacity: selected < 0 || index === selected ? 1 : 0.34 },
          })) }],
      });
    };
    render();
    chart.on('click', ({dataIndex}) => {
      const index = items[dataIndex]?.index;
      if (index !== undefined) choose(selected === index ? -1 : index);
    });
    const observer = new ResizeObserver(render);
    observer.observe(target);
    return () => { observer.disconnect(); chart.dispose(); };
  }, [rows, selected, choose, metric, hasValues]);
  return <div className="freq-rose">
    <div className="freq-mode" role="group" aria-label="玫瑰图指标">
      <button type="button" aria-pressed={!byAttempts} onClick={() => setByAttempts(false)}>题目数量</button>
      <button type="button" aria-pressed={byAttempts} onClick={() => setByAttempts(true)}>练习次数</button>
    </div>
    {hasValues ? <div className="freq-plot" ref={element} role="img"
      aria-label={(stage ? '各阶段' : '各知识点') + (byAttempts ? '练习次数' : '题量') + '玫瑰图'} />
      : <div className="freq-plot freq-placeholder">暂无练习记录</div>}
    {hasValues && <span>花瓣越长，{byAttempts ? '练习次数' : '题量'}越多 · 点选花瓣查看分布</span>}
  </div>;
}

function DistributionRow({ group, detail = false }: { group: PracticeGroup; detail?: boolean }) {
  const counts = values(group);
  const [open, setOpen] = useState(false);
  const name = <span title={group.name}>{group.name}</span>;
  return <>
    <div className={'freq-row' + (detail ? ' freq-child' : '')}>
      {group.types.length ? <button type="button" aria-expanded={open} onClick={() => setOpen(!open)}>
        <i aria-hidden="true" />{name}</button> : name}
      <div className="freq-track" aria-hidden="true">
        {group.total > 0 && [1, 2, 3, 0].map(i => counts[i] > 0 &&
          <i key={i} title={labels[i] + ' · ' + counts[i] + ' 题'}
             style={{ background: colors[i], flexGrow: counts[i] }} />)}
      </div>
      {counts.map((n, i) => <span key={i} className={n ? 'freq-value' : 'freq-zero'}>
        <small>{labels[i]}</small>{fmt(n)}</span>)}
      <strong><small>总题数</small>{fmt(group.total)}</strong>
    </div>
    {open && group.types.map(type => <DistributionRow key={type.name} group={type} detail />)}
  </>;
}

export default function PracticeOverview({ practice }: { practice: UserCenterPayload['practice'] }) {
  const [stage, setStage] = useState(false);
  const { overview, points, stages } = practice;
  const [selected, choose] = useState(-1);
  const rows = stage ? stages : points;
  const data = rows[selected] || overview;
  const counts = values(data);
  const rate = data.total ? 100 * (data.total - counts[0]) / data.total : 0;
  return <section className="panel freq">
    <header><h2>练习概览</h2>
      <div className="freq-toolbar"><div role="group" aria-label="统计维度">
        {['知识点统计', '阶段分析'].map((label, i) =>
          <button key={label} type="button" aria-pressed={stage === !!i}
            onClick={() => {setStage(!!i); choose(-1);}}>{label}</button>)}
      </div></div>
    </header>
    {!overview.total ? <p className="freq-empty">当前没有可练习的题目</p> : <>
      <div className="freq-summary">
        {rows.some(g => g.total) ? <Rose rows={rows} selected={selected} choose={choose} stage={stage} />
          : <p className="freq-empty">暂无分组题目</p>}
        <div className="freq-breakdown">
          <select aria-label="查看分组" value={selected} onChange={e => choose(Number(e.target.value))}>
            <option value={-1}>全部题目</option>
            {rows.map((g,i) => <option key={i} value={i}>{g.name}</option>)}
          </select>
          <div aria-live="polite">
            <div className="freq-progress">
              <div><span>已练题目</span><strong>{fmt(data.total-counts[0])}<em> / {fmt(data.total)} 题</em></strong></div>
              <div><span>累计练习</span><strong>{fmt(data.attempts)}<em> 次</em></strong></div>
            </div>
            <div className="freq-meter" title={`已练题目占比 ${+rate.toFixed(1)}%`}>
              <div style={{width: rate + '%'}} />
            </div>
            {labels.map((label,i) => <div key={label} className="freq-stat">
              <span><i style={{background:colors[i]}} />{label}</span>
              <strong>{fmt(counts[i])}<em> 题</em></strong>
            </div>)}
          </div>
        </div>
      </div>
      <div className="freq-line"><h3>{stage ? '阶段明细' : '知识点明细'}</h3>
        <span>{stage ? '展开阶段查看各题型' : rows.length + ' 个知识点'}</span></div>
      <div className="freq-row freq-columns" aria-hidden="true">
        <span>{stage ? '适用阶段' : '知识点'}</span><span>练习次数分布</span>
        {labels.map((label, i) => <span key={label}><i style={{background:colors[i]}} />{label}</span>)}<span>总题数</span>
      </div>
      {rows.map((g, i) => <DistributionRow key={String(stage) + i} group={g} />)}
      {!rows.length && <p className="freq-empty">暂无分组数据</p>}
      <footer>每道题按提交次数归类，重复练习会更新分组。旧记录仅保留最后一次作答，按 1 次起计。总题数按题目去重。</footer>
    </>}
  </section>;
}
