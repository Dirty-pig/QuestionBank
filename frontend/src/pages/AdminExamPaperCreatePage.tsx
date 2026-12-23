import { FormEvent, useEffect, useRef, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { createAdminExamPaper, editAssembly, fetchAssemblyCandidates, fetchAssemblyCategories, fetchAssemblyStages, generateAssembly, saveAssembly } from '../api';
import { AssemblyQuestion } from '../components/AssemblyQuestion';
import { AiGradingToggle } from '../components/AiGrading';
import { ExamScoreToggle } from '../components/ExamScoreToggle';
import { assemblyNames, scoreText } from '../paperAssembly';
import type { AssemblyCandidates, AssemblyCategory, AssemblyConfig, AssemblyItem, AssemblyPreview, AssemblyRatioMode, AssemblyStage } from '../paperAssembly';

const initial = { name: '', total: '100', passPoint: '60', duration: '120', paperType: '2', ratios: ['50', '30', '20'], scopes: [] as AssemblyConfig['scopes'], scaledScore: false, aiGrading: false };
const ratioLabels = { type: '题型', stage: '入岗阶段', bank: '各组及通识' };

function parseRatio(draft: string): number {
  const input = draft.trim();
  if (!input) return 0;
  return /^(?:\d+(?:\.\d?)?|\.\d)$/.test(input) ? Number(input) : NaN;
}

function ratioTarget(total: number | null, ratio: number) {
  return total === null || !Number.isFinite(ratio) ? '目标 —' : `目标 ${scoreText(total * ratio / 100)} 分`;
}

function parseTotal(input: string): number | null {
  const value = input.trim();
  if (!/^(?:\d+(?:\.\d?)?|\.\d)$/.test(value)) return null;
  const total = Number(value);
  return total >= 0.1 && total <= 1000 ? total : null;
}
const typeName = (id: number) => ({ 1: '单选题', 2: '多选题', 4: '填空题', 5: '简答题' }[id] || '题目');

export function AdminExamPaperCreatePage() {
  const navigate = useNavigate();
  const [form, setForm] = useState(initial);
  const total = parseTotal(form.total);
  const [ratioMode, setRatioMode] = useState<AssemblyRatioMode>('type');
  const [quotaInputs, setQuotaInputs] = useState<Record<'stage' | 'bank', Record<string, string>>>({ stage: {}, bank: {} });
  const [stages, setStages] = useState<AssemblyStage[]>([]);
  const [stageError, setStageError] = useState('');
  const quotaOptions = ratioMode === 'stage' ? stages.map(stage => ({ key: String(stage.id), name: stage.name }))
    : ratioMode === 'bank' ? form.scopes.map(({ field }) => ({ key: field, name: field })) : [];
  const quotaChoices = ratioMode === 'type' ? [] : quotaOptions.map(({ key, name }) => {
    const draft = quotaInputs[ratioMode][key] ?? '';
    return { key, name, draft, ratio: parseRatio(draft) };
  });
  const quotas = quotaChoices.filter(choice => choice.ratio > 0).map(({ key, ratio }) => ({ key, ratio }));
  const config: AssemblyConfig = {
    ...form, ratios: form.ratios.map(parseRatio), total: total ?? 0, ratioMode, quotas,
    passPoint: form.passPoint === '' ? NaN : Number(form.passPoint),
    duration: Number(form.duration),
  };
  const [mode, setMode] = useState('auto');
  const [categories, setCategories] = useState<AssemblyCategory[]>([]);
  const [loading, setLoading] = useState(true);
  const [search, setSearch] = useState('');
  const [preview, setPreview] = useState<AssemblyPreview | null>(null);
  const [signature, setSignature] = useState('');
  const [busy, setBusy] = useState(false);
  const lock = useRef(false);
  const [error, setError] = useState('');
  const [replacing, setReplacing] = useState<AssemblyItem | null>(null);
  const [different, setDifferent] = useState(false);
  const [candidateSearch, setCandidateSearch] = useState('');
  const [query, setQuery] = useState('');
  const [page, setPage] = useState(1);
  const [candidates, setCandidates] = useState<AssemblyCandidates | null>(null);
  const [candidateError, setCandidateError] = useState('');
  const [scoreDrafts, setScoreDrafts] = useState<Record<number, string>>({});
  const pendingScores = !!preview?.items.some(i => scoreDrafts[i.question.questionId] !== undefined
    && Number(scoreDrafts[i.question.questionId]) !== i.question.questionPoint);
  const dirty = !!preview && JSON.stringify(config) !== signature;
  const canForceSave = preview?.canForceSave === true;
  const saveBlockReason = dirty
    ? '配置已修改，请重新生成。当前仍为上次生成的预览。'
    : pendingScores
      ? '有尚未应用的分值修改，请先点击“应用分值”或恢复原值。'
      : preview && !preview.canSave && !canForceSave ? preview.messageInfo : '';
  const ratioValues = ratioMode === 'type' ? config.ratios : quotaChoices.map(choice => choice.ratio);
  const ratioSum = Math.round(ratioValues.reduce((a, b) => a + b * 10, 0)) / 10;
  const ratiosValid = ratioSum === 100 && quotas.length <= 16
    && ratioValues.every(ratio => ratio >= 0 && ratio <= 100 && Math.abs(ratio * 10 - Math.round(ratio * 10)) < 0.00001);

  const loadCategories = () => {
    setLoading(true); setError('');
    void fetchAssemblyCategories().then(setCategories).catch(e => setError(e.message)).finally(() => setLoading(false));
  };
  useEffect(loadCategories, []);
  const loadStages = () => {
    setStageError('');
    void fetchAssemblyStages().then(setStages).catch(e => setStageError(e.message));
  };
  useEffect(() => {
    if (ratioMode === 'stage' && !stages.length) loadStages();
  }, [ratioMode]);
  useEffect(() => {
    if (!replacing) return;
    const previous = document.activeElement as HTMLElement | null;
    const overflow = document.body.style.overflow;
    document.body.style.overflow = 'hidden';
    const modal = document.querySelector<HTMLElement>('.assembly-modal');
    modal?.focus();
    const keyboard = (event: KeyboardEvent) => {
      if (event.key === 'Escape' && !lock.current) setReplacing(null);
      if (event.key !== 'Tab' || !modal) return;
      const nodes = Array.from(modal.querySelectorAll<HTMLElement>('button:not(:disabled), input:not(:disabled), summary, [tabindex="0"]'));
      if (!nodes.length) { event.preventDefault(); return; }
      if (event.shiftKey && (document.activeElement === nodes[0] || document.activeElement === modal)) {
        event.preventDefault(); nodes[nodes.length - 1].focus();
      } else if (!event.shiftKey && (document.activeElement === nodes[nodes.length - 1] || document.activeElement === modal)) {
        event.preventDefault(); nodes[0].focus();
      }
    };
    document.addEventListener('keydown', keyboard);
    return () => { document.body.style.overflow = overflow; document.removeEventListener('keydown', keyboard); if (previous?.isConnected) previous.focus(); };
  }, [replacing?.question.questionId]);
  useEffect(() => {
    if (!replacing || !preview) return;
    const controller = new AbortController();
    setCandidates(null); setCandidateError('');
    void fetchAssemblyCandidates(preview.generationId, replacing.question.questionId, different, query, page, controller.signal)
      .then(value => { if (!controller.signal.aborted) setCandidates(value); }).catch(e => { if (!controller.signal.aborted) setCandidateError(e.message); });
    return () => controller.abort();
  }, [replacing, preview?.generationId, different, query, page]);

  const change = <K extends keyof typeof initial>(key: K, value: (typeof initial)[K]) => setForm(current => ({ ...current, [key]: value }));
  const toggleField = (field: string) => change('scopes', config.scopes.some(s => s.field === field)
    ? config.scopes.filter(s => s.field !== field) : [...config.scopes, { field, points: [] }]);
  const togglePoint = (category: AssemblyCategory, point: string) => {
    const scope = config.scopes.find(s => s.field === category.name);
    const selected = !scope ? [] : scope.points.length ? scope.points : category.points.map(p => p.name);
    const next = selected.includes(point) ? selected.filter(p => p !== point) : [...selected, point];
    change('scopes', [...config.scopes.filter(s => s.field !== category.name), ...(next.length ? [{ field: category.name, points: next.length === category.points.length ? [] : next }] : [])]);
  };
  const run = async (task: () => Promise<void>) => {
    if (lock.current) return;
    lock.current = true; setBusy(true); setError('');
    try { await task(); } catch (e) { setError(e instanceof Error ? e.message : '操作失败，请重试'); }
    finally { lock.current = false; setBusy(false); }
  };
  const generate = (event: FormEvent) => {
    event.preventDefault();
    if (total === null) {
      setError('总分须在 0.1 到 1000 分之间，最多一位小数。');
      return;
    }
    if (!Number.isInteger(config.passPoint) || config.passPoint < 0 || config.passPoint > total) {
      setError('及格分须为 0 到总分之间的整数。');
      return;
    }
    if (!Number.isInteger(config.duration) || config.duration < 1 || config.duration > 1440) {
      setError('考试时间须为 1～1440 分钟的整数。');
      return;
    }
    if (mode === 'auto' && (!ratiosValid || !config.scopes.length)) return;
    if (mode === 'auto' && preview && !window.confirm('重新生成会替换当前预览，并丢弃本次手工换题和分值调整，是否继续？')) return;
    void run(async () => {
      if (mode === 'manual') {
        const response = await createAdminExamPaper({ paperName: config.name, paperType: config.paperType, time: config.duration,
          passPoint: config.passPoint, paperPoint: config.total, questionKnowledgePointRate: {}, scaledScore: form.scaledScore, aiGrading: form.aiGrading });
        if (response.result !== 'success' || !response.generatedId) throw new Error(response.messageInfo || '创建失败');
        navigate(`/admin/exam-papers/${response.generatedId}`); return;
      }
      const result = await generateAssembly(config);
      setPreview(result); setSignature(JSON.stringify(config)); setScoreDrafts({});
    });
  };
  const saveDraft = (ignoreRatioWarning = false) => {
    if (!preview || dirty || pendingScores ||
        !(ignoreRatioWarning ? preview.canForceSave : preview.canSave)) return;
    void run(async () => {
      const result = await saveAssembly(preview.generationId, preview.revision, ignoreRatioWarning);
      if (!result.generatedId) throw new Error('保存失败，请重试');
      navigate(`/admin/exam-papers/${result.generatedId}`);
    });
  };
  const replace = (candidate: AssemblyItem) => {
    if (!preview || !replacing) return;
    const delta = candidate.question.questionPoint - replacing.question.questionPoint;
    if (delta && !window.confirm(`替换后总分由 ${preview.actualTotal} 分变为 ${scoreText(preview.actualTotal + delta)} 分，分数比例也会变化。确认替换？`)) return;
    void run(async () => {
      setPreview(await editAssembly({ generationId: preview.generationId, revision: preview.revision, questionId: replacing.question.questionId,
        replacementId: candidate.question.questionId, fingerprint: candidate.fingerprint }));
      setScoreDrafts(drafts => { const next = { ...drafts }; delete next[replacing.question.questionId]; delete next[candidate.question.questionId]; return next; });
      setReplacing(null);
    });
  };

  return <div className="page-stack assembly-page">
    <section className="panel">
      <div className="panel-heading"><h2>创建新试卷</h2><Link className="ghost-button" to="/admin/exam-papers">返回列表</Link></div>
      <form onSubmit={generate}><fieldset disabled={busy} className="assembly-fieldset">
        <div className="filter-grid">
          <label>组卷方式<select value={mode} onChange={e => setMode(e.target.value)}><option value="auto">自动组卷</option><option value="manual">手动组卷</option></select></label>
          <label>试卷名称<input required maxLength={40} value={config.name} onChange={e => change('name', e.target.value)} /></label>
          <label>总分<input required type="text" inputMode="decimal" maxLength={12} value={form.total}
            onChange={event => change('total', event.target.value)}
            onBlur={() => { if (total !== null) change('total', String(total)); }} /></label>
          <label>及格分数<input required type="number" min="0" max={total ?? undefined} step="1" value={form.passPoint} onChange={e => change('passPoint', e.target.value)} /></label>
          <label>考试时间（分钟）<input required type="number" min="1" max="1440" step="1" value={form.duration} onChange={e => change('duration', e.target.value)} /></label>
          <label>试卷类型<select value={config.paperType} onChange={e => change('paperType', e.target.value)}><option value="1">随机试卷</option><option value="2">模拟考试</option><option value="3">专家试卷</option></select></label>
        </div>
        <AiGradingToggle checked={form.aiGrading} onChange={value => change('aiGrading', value)} />
        <ExamScoreToggle checked={form.scaledScore} onChange={value => change('scaledScore', value)}
          passText={form.scaledScore && total !== null && form.passPoint !== '' ? `及格线 ${scoreText(config.passPoint * 100 / total)}%` : undefined} />
        {form.scaledScore && <p className="status-note">保存草稿时锁定当前及格比例。之后增删题目或调整分值，最终成绩按实际卷面满分折算。</p>}
        {mode === 'auto' && <>
          <h3>组卷比例</h3>
          <div className="filter-grid"><label>比例依据<select value={ratioMode} onChange={e => setRatioMode(e.target.value as AssemblyRatioMode)}>
            {Object.entries(ratioLabels).map(([key, label]) => <option key={key} value={key}>{label}</option>)}
          </select></label></div>
          <p className="status-note">按分值分配，建议实际比例与目标相差不超过 5 个百分点。空白按 0% 处理。{ratioMode === 'type' ? '选择题包含单选和多选。' : '同一题最多计入一个分组。'}</p>
          {ratioMode === 'type' ? <div className="assembly-ratios">{assemblyNames.map((name, index) => <label key={name}>{name}占比（%）
            <input inputMode="decimal" maxLength={7} value={form.ratios[index]} aria-invalid={!Number.isFinite(config.ratios[index]) || config.ratios[index] > 100}
              onChange={e => change('ratios', form.ratios.map((r, i) => i === index ? e.target.value : r))} />
            <span>{ratioTarget(total, config.ratios[index])}</span></label>)}</div>
          : <div className="assembly-ratios">{quotaChoices.map(({ key, name, draft, ratio }) => <label key={key}>{name}占比（%）
            <input inputMode="decimal" maxLength={7} value={draft} aria-invalid={!Number.isFinite(ratio) || ratio > 100} onChange={e => {
              const value = e.target.value;
              setQuotaInputs(current => ({ ...current, [ratioMode]: { ...current[ratioMode], [key]: value } }));
            }} /><span>{ratioTarget(total, ratio)}</span></label>)}</div>}
          {ratioMode === 'stage' && stageError && <p className="assembly-warning" role="alert">{stageError} <button type="button" className="ghost-button" onClick={loadStages}>重新加载阶段</button></p>}
          {ratioMode === 'bank' && !config.scopes.length && <p className="status-note">从下方选择各组或通识的分类范围，即可设置各自占比。</p>}
          {quotas.length > 16 && <p className="assembly-warning">最多为 16 个分组设置正比例。</p>}
          <p className={ratiosValid ? 'status-note' : 'assembly-warning'}>
            {Number.isFinite(ratioSum) && ratioValues.every(ratio => ratio <= 100)
              ? `比例合计 ${ratioSum}% / 100%` : '占比须在 0～100% 之间，最多一位小数。'}
          </p>
          <h3>分类范围</h3><p className="status-note">选择一级分类包含其下全部二级分类，也可展开只选部分。计数按题目去重，生成时会进一步排除内容或分值无效的题目。</p>
          <label>搜索分类<input value={search} onChange={e => setSearch(e.target.value)} placeholder="一级或二级分类名称" /></label>
          {loading ? <p>正在加载分类…</p> : !categories.length ? <button type="button" className="ghost-button" onClick={loadCategories}>重新加载分类</button> :
            <div className="assembly-categories">{categories.filter(c => c.name.includes(search) || c.points.some(p => p.name.includes(search))).map(c => {
              const scope = config.scopes.find(s => s.field === c.name);
              return <div className="assembly-category" key={c.name}>
                <label><input type="checkbox" checked={!!scope && !scope.points.length} ref={el => { if (el) el.indeterminate = !!scope && !!scope.points.length; }} onChange={() => {
                  if (scope?.points.length) change('scopes', config.scopes.map(s => s.field === c.name ? { field: c.name, points: [] } : s)); else toggleField(c.name);
                }} /><strong>{c.name}</strong><span>{c.amount} 题</span></label>
                <details><summary>选择二级分类{scope?.points.length ? `（已选 ${scope.points.length} 项）` : ''}</summary>
                  {c.points.map(p => <label key={p.name}><input type="checkbox" checked={!!scope && (!scope.points.length || scope.points.includes(p.name))} onChange={() => togglePoint(c, p.name)} />{p.name}<span>{p.amount} 题</span></label>)}
                  {!c.points.length && <p className="status-note">暂无二级分类</p>}
                </details>
              </div>;
            })}</div>}
          <p className="status-note">已选择 {config.scopes.length} 个一级分类范围</p>
        </>}
        <button className="primary-button" type="submit" disabled={busy || (mode === 'auto' && (!ratiosValid || !config.scopes.length))}>
          {busy ? '处理中…' : mode === 'manual' ? '创建空白草稿' : preview ? '重新生成试卷' : '生成试卷并预览'}</button>
      </fieldset></form>
    </section>
    {error && <div className="error-banner" role="alert">{error}</div>}
    {preview && mode === 'auto' && <section className="panel" aria-label="整卷预览">
      <div className="panel-heading"><h2>整卷预览 · {preview.config.name}</h2><span>{preview.items.length} 题 / 实际 {scoreText(preview.actualTotal)} 分</span></div>
      <p>目标 {preview.config.total} 分 · {preview.config.scaledScore ? `百分制及格 ${scoreText(preview.config.passPoint * 100 / preview.config.total)}%` : `及格 ${preview.config.passPoint} 分`} · {preview.config.duration} 分钟 · {preview.config.aiGrading ? 'AI 评卷' : '常规评卷'}</p>
      {preview.excludedCount > 0 && <p className="assembly-warning">已排除 {preview.excludedCount} 道内容或分值无效的候选题。</p>}
      <div className="table-shell"><table className="data-table"><thead><tr><th>{ratioLabels[preview.config.ratioMode ?? 'type']}</th><th>目标分数</th><th>实际分数</th><th>目标比例</th><th>实际比例</th><th>题量</th><th>可用题量</th></tr></thead>
        <tbody>{preview.stats.map((s, i) => <tr key={s.name}><td>{s.name}</td><td>{scoreText(s.targetScore)}</td><td>{scoreText(s.actualScore)}</td><td>{s.targetRatio}%</td><td>{scoreText(s.actualRatio)}%</td><td>{s.count}</td><td>{preview.candidateCounts[i]}</td></tr>)}</tbody></table></div>
      <p id="assembly-save-status" className={saveBlockReason || canForceSave ? 'assembly-warning' : 'status-note'} role="status">
        {saveBlockReason ? `暂不能保存草稿。${saveBlockReason}` : canForceSave
          ? `${preview.messageInfo}可调整分值，或强行使用当前方案保存草稿。` : preview.messageInfo}
      </p>
      <div className="secondary-actions">
        <button className="primary-button" type="button" aria-describedby="assembly-save-status"
          disabled={busy || dirty || pendingScores || !preview.canSave} onClick={() => saveDraft()}>
          {busy ? '处理中…' : '保存为草稿'}
        </button>
        {canForceSave && <button className="ghost-button" type="button" aria-describedby="assembly-save-status"
          disabled={busy || dirty || pendingScores} onClick={() => saveDraft(true)}>强行使用</button>}
      </div>
      <div className="assembly-paper">{preview.items.map((item, index) => <article key={item.question.questionId} className="assembly-paper-question">
        <div className="panel-heading"><strong>第 {index + 1} 题 · {typeName(item.question.questionTypeId)} · {item.question.questionPoint} 分</strong>
          <button type="button" className="ghost-button" disabled={busy || dirty || pendingScores} onClick={() => { setReplacing(item); setDifferent(false); setCandidateSearch(''); setQuery(''); setPage(1); }}>替换题目</button></div>
        <p className="status-note">ID {item.question.questionId} · {item.question.fieldName} / {item.question.pointName}
          {item.ratioGroup && preview.config.ratioMode === 'stage' ? ` · ${stages.find(stage => String(stage.id) === item.ratioGroup)?.name ?? item.ratioGroup}` : ''}</p>
        <AssemblyQuestion item={item} />
        <form className="assembly-score" onSubmit={e => { e.preventDefault(); const value = Number(new FormData(e.currentTarget).get('score')); void run(async () => {
          setPreview(await editAssembly({ generationId: preview.generationId, revision: preview.revision, questionId: item.question.questionId, score: value }));
          setScoreDrafts(drafts => { const next = { ...drafts }; delete next[item.question.questionId]; return next; });
        }); }}><label>试卷内分值<input name="score" aria-label={`第 ${index + 1} 题分值`} type="number" min="0.1" max="1000" step="0.1" required value={scoreDrafts[item.question.questionId] ?? item.question.questionPoint}
          onChange={e => setScoreDrafts(drafts => ({ ...drafts, [item.question.questionId]: e.target.value }))} disabled={busy || dirty} /></label>
          <button className="ghost-button" disabled={busy || dirty}>应用分值</button></form>
      </article>)}</div>
    </section>}
    {replacing && preview && <div className="assembly-modal-backdrop"><section className="panel assembly-modal" tabIndex={-1} role="dialog" aria-modal="true" aria-label="替换题目">
      <div className="panel-heading"><h2>替换 {typeName(replacing.question.questionTypeId)} · 原 {replacing.question.questionPoint} 分</h2><button className="ghost-button" disabled={busy} onClick={() => setReplacing(null)}>关闭</button></div>
      <p className="status-note">候选来自原分类范围，已排除卷内题目。</p>
      <form className="assembly-candidate-filters" onSubmit={e => { e.preventDefault(); setQuery(candidateSearch); setPage(1); }}>
        <label>搜索候选题<input value={candidateSearch} maxLength={100} onChange={e => setCandidateSearch(e.target.value)} /></label><button className="ghost-button">搜索</button>
        <label><input type="checkbox" checked={different} onChange={e => { setDifferent(e.target.checked); setPage(1); }} />允许不同分值</label>
      </form>
      {candidateError && <div role="alert" className="error-banner">{candidateError}</div>}
      {!candidates && !candidateError ? <p>正在加载候选题…</p> : candidates && <>
        <p>{candidates.total ? `共 ${candidates.total} 道候选题` : '暂无符合条件的候选题，可允许不同分值或调整搜索词。'}</p>
        {candidates.items.map(item => <article key={item.question.questionId} className="assembly-paper-question">
          <div className="panel-heading"><strong>ID {item.question.questionId} · {item.question.questionPoint} 分</strong><button disabled={busy || dirty} className="primary-button" onClick={() => replace(item)}>替换为此题</button></div><AssemblyQuestion item={item} />
        </article>)}
        <div className="pagination-bar"><button className="ghost-button" disabled={page <= 1 || busy} onClick={() => setPage(p => p - 1)}>上一页</button><span>第 {page} 页</span><button className="ghost-button" disabled={page * 8 >= candidates.total || busy} onClick={() => setPage(p => p + 1)}>下一页</button></div>
      </>}
      {error && <div className="error-banner" role="alert">{error}</div>}
    </section></div>}
  </div>;
}
