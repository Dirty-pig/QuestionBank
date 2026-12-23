import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { ApiError, fetchExam, saveExamDraft, submitExam, uploadStudentQuestionImage } from '../api';
import { useAuth } from '../App';
import { useExamNavigation } from '../examNavigation';
import { selectQuestionOption } from '../questionOptions';
import { useExamFullscreen } from '../useExamFullscreen';
import { protectedQuestionContent } from '../protectedQuestionContent';
import type { AnswerSheetItemPayload, ExamPayload } from '../types';

type Sheet = Record<number, AnswerSheetItemPayload>;
const clockText = (seconds: number) => [Math.floor(seconds / 3600), Math.floor(seconds % 3600 / 60), seconds % 60].map(n => String(n).padStart(2, '0')).join(':');
const localKey = (id: number) => `member-exam-draft-${id}`;
const confirmationKey = (id: number) => `member-exam-saved-${id}`;
function newEntryId() {
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  bytes[6] = (bytes[6] & 15) | 64;
  bytes[8] = (bytes[8] & 63) | 128;
  const text = Array.from(bytes, value => value.toString(16).padStart(2, '0')).join('');
  return `${text.slice(0, 8)}-${text.slice(8, 12)}-${text.slice(12, 16)}-${text.slice(16, 20)}-${text.slice(20)}`;
}
const saveTime = new Intl.DateTimeFormat('zh-CN', {
  timeZone: 'Asia/Shanghai', hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23',
});

export function ExamPage() {
  const { examPaperId } = useParams();
  return <ExamAttempt key={examPaperId} examPaperId={examPaperId} />;
}

function ExamAttempt({ examPaperId }: { examPaperId?: string }) {
  const auth = useAuth();
  const { lock, release, notice: navigationNotice, paperId: lockedPaperId } = useExamNavigation();
  const { started, ready, pending, error: fullscreenError, enter, exit, canInteract } = useExamFullscreen();
  const [payload, setPayload] = useState<ExamPayload | null>(null);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [sheet, setSheet] = useState<Sheet>({});
  const [remaining, setRemaining] = useState(0);
  const [completed, setCompleted] = useState(false);
  const [unavailable, setUnavailable] = useState(false);
  const [loadAttempt, setLoadAttempt] = useState(0);
  const [submitting, setSubmitting] = useState(false);
  const [saveStatus, setSaveStatus] = useState('尚未暂存');
  const [lastSavedAt, setLastSavedAt] = useState<number | null>(null);
  const [current, setCurrent] = useState(0);
  const [cardOpen, setCardOpen] = useState(false);
  const [uploading, setUploading] = useState(false);
  const inputFile = useRef<HTMLInputElement | null>(null);
  const uploadTarget = useRef(0);
  const nodes = useRef<Record<number, HTMLDivElement | null>>({});
  const liveSheet = useRef<Sheet>({});
  const revision = useRef(0);
  const changeId = useRef(0);
  const savedChangeId = useRef(0);
  const saving = useRef<Promise<void> | null>(null);
  const submitLock = useRef(false);
  const autoSubmit = useRef(false);
  const serverClock = useRef({ now: 0, synced: 0, deadline: 0 });
  const entryIds = useRef<Record<string, string>>({});
  const serverLockSeen = useRef(false);

  useLayoutEffect(() => {
    if (started && examPaperId) lock(Number(examPaperId));
  }, [started, examPaperId, loadAttempt, lock]);

  useEffect(() => {
    if (completed || unavailable) exit();
  }, [completed, unavailable, exit]);

  const cache = (answers: Sheet, id: number) => {
    try { sessionStorage.setItem(localKey(id), JSON.stringify({ revision: revision.current, answers })); } catch { /* Server autosave remains available. */ }
  };
  const syncClock = (now: number, deadline: number) => {
    serverClock.current = { now, deadline, synced: performance.now() };
    setRemaining(Math.max(0, Math.ceil((deadline - now) / 1000)));
  };
  useEffect(() => {
    let active = true;
    if (!examPaperId || !started) return;
    setPayload(null); setCompleted(false); setUnavailable(false); setError(''); setNotice(''); setLastSavedAt(null);
    serverLockSeen.current = false;
    autoSubmit.current = false; submitLock.current = false;
    const entryId = entryIds.current[examPaperId] ||= newEntryId();
    void fetchExam(examPaperId, entryId).then(result => {
      if (!active) return;
      revision.current = result.revision; changeId.current = savedChangeId.current = 0;
      let answers = result.draftAnswers || {};
      setSaveStatus(result.revision > 0 ? '答案已保存' : '尚未暂存');
      if (!result.submitted) try {
        const saved = JSON.parse(sessionStorage.getItem(confirmationKey(result.examHistoryId)) || 'null');
        if (saved?.revision === result.revision && Number.isFinite(saved.at)) setLastSavedAt(saved.at);
        const local = JSON.parse(sessionStorage.getItem(localKey(result.examHistoryId)) || 'null');
        if (local && local.revision === result.revision) { answers = local.answers; changeId.current++; setSaveStatus('正在恢复本页未保存答案…'); }
      } catch { /* Ignore an incompatible local recovery record. */ }
      liveSheet.current = answers; setSheet(answers); setCompleted(result.submitted); setPayload(result);
      if (result.submitted) release(Number(examPaperId));
      void auth.checkSession().catch(() => { /* A temporary outage keeps the recovered exam available. */ });
      setCurrent(result.items[0]?.question.questionId || 0); syncClock(result.serverNow, result.deadline);
    }).catch(e => {
      if (!active) return;
      if (e instanceof ApiError) release(Number(examPaperId));
      setError(e.message);
    });
    return () => { active = false; };
  }, [examPaperId, started, loadAttempt, release, auth.checkSession]);

  useEffect(() => {
    if (auth.activeExamPaperId === Number(examPaperId)) { serverLockSeen.current = true; return; }
    if (!payload || completed || unavailable || !serverLockSeen.current || auth.activeExamPaperId !== undefined) return;
    let active = true;
    void fetchExam(String(payload.examPaperId)).then(final => {
      if (!active || !final.submitted) return;
      liveSheet.current = final.draftAnswers; setSheet(final.draftAnswers); setPayload(final);
      setCompleted(true); release(final.examPaperId); setNotice('考试已结束，可查看已提交的答卷。');
    }).catch(reason => {
      if (active && reason instanceof ApiError && [403, 404].includes(reason.status)) {
        setUnavailable(true); release(payload.examPaperId); setError(reason.message);
      }
    });
    return () => { active = false; };
  }, [auth.activeExamPaperId, examPaperId, payload, completed, unavailable, release]);

  useEffect(() => {
    if (!payload) return;
    for (const item of payload.items) {
      const id = item.question.questionId, root = nodes.current[id], answer = liveSheet.current[id]?.answer || '';
      if (!root) continue;
      root.querySelectorAll<HTMLInputElement>('input[type="radio"],input[type="checkbox"]').forEach(input => {
        input.checked = item.question.questionTypeId === 2 ? answer.replace(/[,，\s]/g, '').includes(input.value) : input.value === answer;
        input.setAttribute('aria-label', `第 ${payload.items.indexOf(item) + 1} 题选项 ${input.value}`);
      });
      const textarea = root.querySelector('textarea');
      if (textarea) { textarea.value = answer; textarea.maxLength = 8192; textarea.setAttribute('aria-label', `第 ${payload.items.indexOf(item) + 1} 题答案`); }
    }
    const observer = new IntersectionObserver(entries => {
      const visible = entries.filter(e => e.isIntersecting).sort((a, b) => a.boundingClientRect.top - b.boundingClientRect.top);
      if (visible[0]) setCurrent(Number((visible[0].target as HTMLElement).dataset.question));
    }, { rootMargin: '-70px 0px -55% 0px', threshold: 0 });
    Object.values(nodes.current).forEach(node => { if (node) observer.observe(node); });
    return () => observer.disconnect();
  }, [payload]);

  const persist = useCallback(async (): Promise<void> => {
    if (!payload || completed || unavailable || submitLock.current || changeId.current === savedChangeId.current) return;
    if (saving.current) { await saving.current; return persist(); }
    const version = changeId.current, answers = liveSheet.current;
    setSaveStatus('正在保存…');
    const task = (async () => {
      try {
        const result = await saveExamDraft({ exam_history_id: payload.examHistoryId, revision: revision.current, as: answers });
        revision.current = result.revision; savedChangeId.current = version;
        if (result.submitted) {
          release(payload.examPaperId);
          void auth.checkSession().catch(() => { /* Submission is already authoritative. */ });
          setCompleted(true); setNotice('考试已结束，已提交服务器保存的答案。');
          try {
            const final = await fetchExam(String(payload.examPaperId));
            liveSheet.current = final.draftAnswers; setSheet(final.draftAnswers); setPayload(final);
          } catch { /* The authoritative submitted report remains available. */ }
        }
        else {
          syncClock(result.serverNow, result.deadline);
          setLastSavedAt(result.savedAt);
          try {
            sessionStorage.setItem(confirmationKey(payload.examHistoryId),
              JSON.stringify({ revision: result.revision, at: result.savedAt }));
          } catch { /* The confirmed time is still displayed for this page. */ }
          setSaveStatus(version === changeId.current ? '答案已保存' : '有新答案待保存');
          setError('');
        }
        try {
          if (version === changeId.current) sessionStorage.removeItem(localKey(payload.examHistoryId));
          else cache(liveSheet.current, payload.examHistoryId);
        } catch { /* Storage can be disabled by the browser. */ }
      } catch (e) { setSaveStatus('保存失败，答案仍保留在本页'); throw e; }
    })();
    saving.current = task;
    try { await task; } finally { saving.current = null; }
  }, [payload, completed, unavailable, release, auth.checkSession]);

  useEffect(() => {
    if (!payload || completed || changeId.current === savedChangeId.current) return;
    const timer = window.setTimeout(() => { void persist().catch(e => setError(e.message)); }, 600);
    return () => window.clearTimeout(timer);
  }, [sheet, payload, completed, persist]);

  const update = (answers: Sheet) => {
    if (!payload || completed || unavailable || submitting || remaining <= 0) return;
    liveSheet.current = answers; changeId.current++; setSheet(answers); setSaveStatus('有新答案待保存');
    cache(answers, payload.examHistoryId);
  };
  const readInputs = () => {
    if (!payload || !canInteract()) return;
    const next: Sheet = {};
    for (const item of payload.items) {
      const q = item.question, root = nodes.current[q.questionId]; if (!root) continue;
      const answer = q.questionTypeId === 2 ? Array.from(root.querySelectorAll<HTMLInputElement>('input[type="checkbox"]:checked')).map(i => i.value).sort().join(',')
        : q.questionTypeId >= 4 ? root.querySelector('textarea')?.value || '' : root.querySelector<HTMLInputElement>('input[type="radio"]:checked')?.value || '';
      const images = liveSheet.current[q.questionId]?.images || [];
      if (answer.trim() || images.length) next[q.questionId] = { question_type_id: q.questionTypeId, point: q.questionPoint, answer, images };
    }
    update(next);
  };
  const handleSubmit = async (automatic = false) => {
    if (!payload || completed || unavailable || submitLock.current || uploading) return;
    if (!automatic && !canInteract()) return;
    const count = Object.values(liveSheet.current).filter(a => a.answer.trim() || a.images?.length).length;
    if (!automatic && !window.confirm(`已作答 ${count} / ${payload.items.length} 题，${payload.items.length - count} 题未作答。确认提交试卷？`)) return;
    submitLock.current = true; setSubmitting(true); setError('');
    try {
      if (saving.current) await saving.current;
      const result = await submitExam({ exam_history_id: payload.examHistoryId, revision: revision.current, duration: 0, as: liveSheet.current });
      if (result.result !== 'success' || !result.submitted) throw new Error(result.messageInfo || '交卷失败，请重试');
      release(payload.examPaperId);
      void auth.checkSession().catch(() => { /* Submission is already authoritative. */ });
      setCompleted(true); setSaveStatus('答卷已提交'); setNotice(automatic || remaining <= 0 ? '考试时间已结束，已提交服务器保存的答案。' : '交卷成功，可查看作答详情。');
      try {
        const final = await fetchExam(String(payload.examPaperId));
        liveSheet.current = final.draftAnswers; setSheet(final.draftAnswers); setPayload(final);
      } catch { /* Submission succeeded; a report link is kept even if this read fails. */ }
      try {
        sessionStorage.removeItem(localKey(payload.examHistoryId));
        sessionStorage.removeItem(confirmationKey(payload.examHistoryId));
      } catch { /* optional local storage */ }
    } catch (e) { setError(e instanceof Error ? e.message : '交卷失败，答案仍保留在本页，请重试'); }
    finally { submitLock.current = false; setSubmitting(false); }
  };
  useEffect(() => {
    if (!payload || completed) return;
    const timer = window.setInterval(() => {
      const clock = serverClock.current;
      setRemaining(Math.max(0, Math.ceil((clock.deadline - clock.now - (performance.now() - clock.synced)) / 1000)));
    }, 500);
    return () => window.clearInterval(timer);
  }, [payload, completed]);
  useEffect(() => {
    if (payload && !completed && remaining <= 0 && !autoSubmit.current && !uploading) { autoSubmit.current = true; void handleSubmit(true); }
  }, [remaining, payload, completed, uploading]);

  const upload = async (file: File) => {
    if (!payload || !canInteract()) return;
    const id = uploadTarget.current; setUploading(true); setError('');
    try {
      const image = (await uploadStudentQuestionImage(file)).replace(/\\/g, '/');
      if (!/^\/?files\//.test(image)) throw new Error('图片上传失败，请重试');
      const item = payload.items.find(i => i.question.questionId === id); if (!item) return;
      const answer = liveSheet.current[id] || { answer: '', point: item.question.questionPoint, question_type_id: item.question.questionTypeId, images: [] };
      update({ ...liveSheet.current, [id]: { ...answer, images: [...(answer.images || []), image] } });
    } catch (e) { setError(e instanceof Error ? e.message : '图片上传失败'); }
    finally { setUploading(false); }
  };

  const manualSave = async () => {
    if (!payload || completed || submitting || uploading || remaining <= 0 || !canInteract()) return;
    if (changeId.current === savedChangeId.current) {
      setSaveStatus(lastSavedAt ? '答案已保存' : '暂无新答案需要暂存');
      return;
    }
    try { await persist(); }
    catch (e) { setError(e instanceof Error ? e.message : '保存失败，请重试'); }
  };

  const fullscreenGate = <section className="panel exam-fullscreen-gate">
    <h2>{started || lockedPaperId !== null ? '请回到全屏继续考试' : '进入全屏开始考试'}</h2>
    <p>{started || lockedPaperId !== null
      ? '作答已暂停，已输入的内容仍会保留，考试计时继续。'
      : '考试期间请保持全屏并停留在答题页，交卷后可离开。'}</p>
    {payload && <p>剩余时间 {clockText(remaining)}</p>}
    {fullscreenError && <p className="error-banner" role="alert">{fullscreenError}</p>}
    <div className="action-row">
      <button className="primary-button" type="button" disabled={pending} onClick={() => void enter()}>
        {pending ? '正在进入全屏…' : started || lockedPaperId !== null ? '恢复全屏作答' : '全屏开始考试'}
      </button>
      {!started && lockedPaperId === null && <Link className="ghost-button" to="/student/exam-papers">返回考试列表</Link>}
    </div>
  </section>;

  if (!payload) {
    if (!ready) return fullscreenGate;
    return error ? <div className="error-banner" role="alert">{error}<button className="ghost-button" onClick={() => setLoadAttempt(value => value + 1)}>重新加载</button><Link className="ghost-button" to="/student/exam-papers">返回考试列表</Link></div> : <div className="page-state">正在加载考试…</div>;
  }
  const answered = Object.values(sheet).filter(a => a.answer.trim() || a.images?.length).length;
  const paused = !completed && !unavailable && !ready;
  const disabled = paused || completed || unavailable || submitting || remaining <= 0;
  return <>{paused && fullscreenGate}<div className="member-exam-page protected-question-content"
    hidden={paused} {...protectedQuestionContent}>
    <main className="panel member-exam-paper">
      <h2>{payload.paper.name}</h2><p className="member-exam-meta">{payload.paper.scaledScore
        ? `卷面满分 ${payload.paper.total_point} 分 · 百分制及格 ${payload.paper.initialPassPercent}%`
        : `总分 ${payload.paper.total_point} 分 · 及格 ${payload.paper.pass_point} 分`} · 限时 {payload.durationSeconds / 60} 分钟</p>
      {!completed && !unavailable && <p className="status-note" role="status">{navigationNotice || '考试进行中，交卷后可离开本页。断线后请重新登录，从试卷入口继续作答。'}</p>}
      {unavailable && <Link className="ghost-button" to="/student/exam-papers">返回考试列表</Link>}
      {error && <div className="error-banner" role="alert">{error}</div>}
      {notice && <p className="status-note" role="status">{notice}</p>}
      {completed ? <div className="member-exam-finished"><h3>试卷已提交</h3><p>本次答卷已保存，不能继续修改。</p><Link className="primary-button" to={`/student/exam-report/${examPaperId}`}>查看作答详情</Link></div> : null}
      <input ref={inputFile} type="file" accept="image/png,image/jpeg" hidden onChange={e => { const file = e.target.files?.[0]; e.target.value = ''; if (file) void upload(file); }} />
      <fieldset disabled={disabled} className="member-exam-fields" onClick={selectQuestionOption} onInput={readInputs} onChange={readInputs}>
        <ol className="question-render-list">{payload.items.map((item, index) => {
          const id = item.question.questionId;
          return <li key={id} className="member-exam-question"><div data-question={id} ref={node => { nodes.current[id] = node; }}
            dangerouslySetInnerHTML={{ __html: item.html.replace('<span class="question-no"></span>', `<span class="question-no">第 ${index + 1} 题</span>`) }} />
            {item.question.questionTypeId >= 4 && <div className="answer-image-tools">
              <button className="ghost-button" type="button" disabled={uploading || disabled || (sheet[id]?.images?.length || 0) >= 10} onClick={() => { uploadTarget.current = id; inputFile.current?.click(); }}>{uploading ? '上传中…' : '插入图片'}</button>
              {(sheet[id]?.images || []).map((image, i) => <span className="answer-image-chip" key={`${image}-${i}`}><img src={image.startsWith('/') ? image : `/${image}`} alt={`第 ${index + 1} 题图片 ${i + 1}`} /><button type="button" aria-label={`删除第 ${index + 1} 题图片 ${i + 1}`} onClick={() => {
                const next = { ...liveSheet.current[id], images: liveSheet.current[id].images?.filter((_, j) => i !== j) }; update({ ...liveSheet.current, [id]: next });
              }}>×</button></span>)}
            </div>}
          </li>;
        })}</ol>
      </fieldset>
    </main>
    <aside className="panel member-exam-card" aria-label="答题导航">
      <div className="member-exam-timer"><span>{completed ? '考试已结束' : '剩余时间'}</span><strong className={remaining < 300 && !completed ? 'exam-time-warning' : ''}>{completed ? '--:--:--' : clockText(remaining)}</strong></div>
      <div className="panel-heading"><h3>答题卡</h3><button className="ghost-button exam-card-toggle" type="button" aria-expanded={cardOpen} aria-controls="exam-number-panel" onClick={() => setCardOpen(v => !v)}>{cardOpen ? '收起题号' : '展开题号'}</button></div>
      <p aria-live="polite">已作答 {answered} / {payload.items.length} 题</p>
      <div className={`member-exam-numbers ${cardOpen ? 'is-open' : ''}`} id="exam-number-panel"><div className="exam-number-grid">{payload.items.map((item, index) => {
        const id = item.question.questionId, done = !!sheet[id] && (!!sheet[id].answer.trim() || !!sheet[id].images?.length);
        return <button type="button" key={id} aria-label={`第 ${index + 1} 题，${done ? '已作答' : '未作答'}`} aria-current={current === id ? 'step' : undefined} className={`exam-number ${done ? 'is-answered' : ''}`} onClick={() => { nodes.current[id]?.scrollIntoView({ behavior: 'smooth', block: 'start' }); setCurrent(id); }}>{index + 1}</button>;
      })}</div><div className="member-exam-legend"><span><i className="is-answered" />已作答</span><span><i />未作答</span></div></div>
      <p className="member-exam-save" role="status">{completed ? '答卷已提交' : uploading ? '图片上传中…' : saveStatus}</p>
      {!completed && <button type="button" className="primary-button member-exam-submit" disabled={paused || unavailable || submitting || uploading} onClick={() => void handleSubmit()}>{submitting ? '正在交卷…' : remaining <= 0 ? '提交已保存答案' : '提交试卷'}</button>}
      {!completed && lastSavedAt !== null && <p className="member-exam-save">最近暂存 {saveTime.format(lastSavedAt)}（北京时间）</p>}
      {!completed && <button className="ghost-button member-exam-submit" type="button"
        disabled={disabled || uploading || saveStatus === '正在保存…'} onClick={() => void manualSave()}>
        {saveStatus.startsWith('保存失败') ? '重试暂存' : '暂存进度'}
      </button>}
      {completed && <Link className="primary-button member-exam-submit" to={`/student/exam-report/${examPaperId}`}>查看作答详情</Link>}
    </aside>
  </div></>;
}
