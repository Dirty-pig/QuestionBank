import { FormEvent, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { createAdminQuestion, questionImageUrl, updateAdminQuestion, uploadQuestionImage } from '../api';
import { armCategories, parseChoiceStem } from '../armCategories';
import { QuestionCatalogFields } from '../components/QuestionCatalogFields';
import { ManualReview } from '../components/QuestionDuplicateReview';
import type { DuplicateReview } from '../api';
import type { AdminQuestionEditPayload } from '../types';

const QUESTION_TYPES = [
  { id: 1, name: '选择题' },
  { id: 4, name: '填空题' },
  { id: 5, name: '简答题' },
];

const QUESTION_TYPE_LABELS: Record<number, string> = {
  1: '单选题', 2: '多选题', 3: '判断题', 4: '填空题', 5: '简答题', 6: '论述题', 7: '分析题',
};

function QuestionImagePreview({ path, label, onRemove }: { path: string; label: string; onRemove: () => void }) {
  const url = questionImageUrl(path);
  return <div className="q-create-image-preview">
    <a href={url} target="_blank" rel="noreferrer" aria-label={`查看原图：${label}`}>
      <img src={url} alt={label} />
    </a>
    <button className="ghost-button" type="button" onClick={onRemove}>移除图片</button>
  </div>;
}

export function AdminQuestionCreatePage({ initial }: { initial?: AdminQuestionEditPayload }) {
  const navigate = useNavigate();
  const current = initial?.values;
  const initialType = initial?.questionTypeId ?? 1;
  const initialContent = current?.questionContent;
  const [stageName, setStageName] = useState(current?.stageName ?? '');
  const [questionTypeId, setQuestionTypeId] = useState(initialType === 2 ? 1 : initialType);
  const [multiChoice, setMultiChoice] = useState(initialType === 2);
  const [title, setTitle] = useState(initialContent?.title ?? '');
  const [answer, setAnswer] = useState(() => {
    const saved = current?.answer ?? '';
    return initialType <= 2 ? saved.replace(/[、,，\s]/g, '').toUpperCase() : saved;
  });
  const [analysis, setAnalysis] = useState(current?.analysis ?? '');
  const [pointsValue, setPointsValue] = useState(String(current?.points ?? 5));
  const [difficulty, setDifficulty] = useState<string>(current ? armCategories.difficulties[current.difficulty - 1] ?? '' : '简单');
  const [categoryL1, setCategoryL1] = useState(current?.categoryL1 ?? '');
  const [categoryL2, setCategoryL2] = useState(current?.categoryL2 ?? '');
  const [categoryL3, setCategoryL3] = useState(current?.categoryL3 ?? '');
  const [authorName, setAuthorName] = useState(current?.authorName ?? '');
  const [sourceGroup, setSourceGroup] = useState(current?.sourceGroup ?? '');
  const [pastedChoice, setPastedChoice] = useState('');
  const [titleImg, setTitleImg] = useState(initialContent?.titleImg ?? '');

  const [optionKeys, setOptionKeys] = useState<string[]>(() => {
    const keys = Object.keys(initialContent?.choiceList ?? {});
    return keys.length ? keys : ['A', 'B'];
  });
  const [options, setOptions] = useState<Record<string, string>>(initialContent?.choiceList ?? { A: '', B: '' });
  const [optionImgs, setOptionImgs] = useState<Record<string, string>>(initialContent?.choiceImgList ?? {});

  const [fillBlanks, setFillBlanks] = useState<string[]>(() => initialType === 4 ? (current?.answer ?? '').split('|') : ['']);

  const [uploading, setUploading] = useState<string | null>(null);
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  const [saving, setSaving] = useState(false);
  const [review, setReview] = useState<DuplicateReview | null>(null);

  const typeName = initial ? QUESTION_TYPE_LABELS[initialType] : QUESTION_TYPES.find((t) => t.id === questionTypeId)?.name ?? '试题';

  const uploadImage = async (file: File, target: 'title' | string) => {
    if (!/\.(jpe?g|png)$/i.test(file.name)) {
      setError('请选择 JPG、JPEG 或 PNG 图片');
      return;
    }
    if (file.size > 2 * 1024 * 1024) {
      setError('图片大小不能超过 2MB');
      return;
    }
    setUploading(target);
    setError('');
    setMessage('');
    try {
      const url = (await uploadQuestionImage(file)).trim();
      if (!url.startsWith('files/question/')) throw new Error('图片上传失败，请重新选择文件重试');
      if (target === 'title') {
        setTitleImg(url);
      } else {
        setOptionImgs((current) => ({ ...current, [target]: url }));
      }
      setMessage(`已上传图片：${file.name}`);
    } catch (requestError) {
      setError(requestError instanceof Error ? requestError.message : '图片上传失败');
    } finally {
      setUploading(null);
    }
  };

  // ---- 单选/多选 选项动态增删 ----
  const addOption = () => {
    const next = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ'.split('').find((key) => !optionKeys.includes(key));
    if (!next) return;
    setOptionKeys((current) => [...current, next]);
    setOptions((current) => ({ ...current, [next]: '' }));
    setOptionImgs((current) => ({ ...current, [next]: '' }));
  };

  const removeOption = (key: string) => {
    if (optionKeys.length <= 1) return;
    setOptionKeys((current) => current.filter((k) => k !== key));
    setOptions((current) => {
      const { [key]: _removed, ...rest } = current;
      return rest;
    });
    setOptionImgs((current) => {
      const { [key]: _removed, ...rest } = current;
      return rest;
    });
    if (!multiChoice && answer === key) {
      const next = optionKeys.find((k) => k !== key);
      if (next) setAnswer(next);
    }
    if (multiChoice) {
      setAnswer((prev) => prev.split('').filter((c) => c !== key).join(''));
    }
  };

  // 多选答案：勾选字母连写（自动排序，如 "ABD"）
  const toggleMultiOption = (key: string) => {
    setAnswer((prev) => {
      const letters = prev.includes(key) ? prev.replace(key, '') : prev + key;
      return letters.split('').sort().join('');
    });
  };

  // ---- 填空空位动态增删 ----
  const addFillBlank = () => setFillBlanks((current) => [...current, '']);
  const removeFillBlank = (index: number) =>
    setFillBlanks((current) => (current.length <= 1 ? current : current.filter((_, i) => i !== index)));
  const updateFillBlank = (index: number, value: string) =>
    setFillBlanks((current) => current.map((blank, i) => (i === index ? value : blank)));

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    if (!review) await saveQuestion();
  };

  const saveQuestion = async (token?: string) => {
    if (uploading || saving) return;

    // ---- 防空字符：统一 trim（存储与校验都用处理后的值）----
    const norm = (s: string) => (s ?? '').trim();
    const t = {
      title: norm(title),
      analysis: norm(analysis),
    };

    // ---- 恶意内容拦截（防 XSS / 脚本注入）----
    const MALICIOUS = /<script|javascript:|on(click|error|load|mouseover)\s*=/i;
    const rawFields = [
      title, analysis,
      answer, pointsValue, ...optionKeys.map((k) => options[k] ?? ''), ...fillBlanks,
    ];
    if (rawFields.some((v) => MALICIOUS.test(v))) {
      setError('检测到非法内容（脚本/事件注入被拦截）');
      return;
    }

    // ---- 按题型做规范性校验 ----
    let invalid = '';
    if ((!categoryL1 || !categoryL2 || !stageName) && !initial) {
	  invalid = '请选择一级分类、二级分类和适用阶段';
    } else if (!t.title) {
      invalid = '请填写题干 / 情景内容';
    } else if (isChoice) {
      const nonEmptyOptions = optionKeys.filter((key) => (options[key] ?? '').trim() || (initial && optionImgs[key]));
      if (nonEmptyOptions.length < 2) invalid = '选择题至少填写两个选项';
      else if (!answer || answer.split('').some((letter) => !nonEmptyOptions.includes(letter))) invalid = '请选择已有选项作为正确答案';
      else if (!multiChoice && answer.length !== 1) invalid = '单选只能有一个正确答案';
    } else if (questionTypeId === 4) {
      const blanks = fillBlanks.map((b) => b.trim()).filter((b) => b);
      if (blanks.length !== fillBlanks.length || blanks.some(b => b.includes('|'))) invalid = '请逐空填写每个参考答案';
    } else if (questionTypeId >= 3) {
      if (!norm(answer)) invalid = '请填写参考答案';
    }
    if (t.analysis.length > 100000) {
      invalid = '解析内容过长';
    } else if (!/^\d+$/.test(pointsValue.trim()) || Number(pointsValue) < 1 || Number(pointsValue) > 1000) {
      invalid = '题目总分须为 1 至 1000 的整数';
    }
    if (invalid) {
      setError(invalid);
      return;
    }

    // ---- 参考答案长度护栏：answer 列为 VARCHAR(255)，超长会导致存库失败 ----
    let finalAnswer = norm(answer);
    let choiceList: Record<string, string> = {};
    let choiceImgList: Record<string, string> = {};
    if (questionTypeId === 1 || questionTypeId === 2) {
      choiceList = Object.fromEntries(
        optionKeys.filter((key) => (options[key] ?? '').trim() || (initial && optionImgs[key])).map((key) => [key, (options[key] ?? '').trim()]),
      );
      choiceImgList = Object.fromEntries(optionKeys.filter((key) => optionImgs[key]).map((key) => [key, optionImgs[key]]));
    } else if (questionTypeId === 4) {
      // 填空题：多个空答案用 | 连接写入 answer
      finalAnswer = fillBlanks.map((b) => b.trim()).filter((b) => b).join('|');
    }
    if (finalAnswer.length > (questionTypeId >= 5 ? 2000 : 255)) {
      setError(`参考答案过长：${typeName}最多 ${questionTypeId >= 5 ? 2000 : 255} 个字符`);
      return;
    }

    const payload = {
      name: t.title.slice(0, 10) || t.title,
      content: '',
      question_type_id: isChoice && multiChoice ? 2 : questionTypeId,
      create_time: new Date().toISOString(),
      creator: '',
      answer: finalAnswer,
      analysis: t.analysis,
      points: Number(pointsValue),
      difficulty: difficulty ? armCategories.difficulties.findIndex((value) => value === difficulty) + 1 : current?.difficulty ?? 1,
	  categoryL1, categoryL2, categoryL3, authorName, sourceGroup,
	  stageName,
      pointList: [],
      answerStageId: 0,
      answerStageCreator: 0,
      questionContent: {
        title: t.title,
        titleImg,
        choiceList,
        choiceImgList,
      },
    };
    setSaving(true);
    setError('');
    setMessage('');
    try {
      const updated = initial
        ? await updateAdminQuestion(initial.questionId, {
          version: initial.values.version,
          points: payload.points, difficulty: payload.difficulty, answer: payload.answer, analysis: payload.analysis,
          categoryL1, categoryL2, categoryL3, stageName, authorName, sourceGroup, questionContent: payload.questionContent,
        })
        : null;
      const created = initial ? null : await createAdminQuestion(payload,token);
      if (created?.result === 'review' && created.object) {
        setReview(created.object);
        if (token) setError('题库或内容有变化，请重新确认最新结果。');
        return;
      }
      const response = (updated ?? created)!;
      if (response.result !== 'success') {
        setError(response.messageInfo || '保存试题失败');
        return;
      }
      if (initial) {
        navigate(`/admin/questions/${initial.questionId}`, { replace: true });
        return;
      }
      setMessage('试题已保存');
      setReview(null);
    } catch (requestError) {
      setError(requestError instanceof Error ? requestError.message : '保存试题失败');
      return;
    } finally {
      setSaving(false);
    }
    resetQuestion();
  };

  const resetQuestion = () => {
    setReview(null);
    setError('');
    setTitle('');
    setAnalysis('');
    setTitleImg('');
    setAnswer('');
    setOptionKeys(['A', 'B']);
    setOptions({ A: '', B: '' });
    setOptionImgs({ A: '', B: '' });
    setFillBlanks(['']);
	setPastedChoice('');
  };

  const isChoice = questionTypeId === 1;

  return (
    <div className="page-stack">
      {review && <ManualReview review={review} busy={saving} error={error}
        back={() => { setReview(null); setError(''); }}
        skip={() => { resetQuestion(); setMessage('已跳过本题，未新增试题'); }}
        save={() => void saveQuestion(review.token)} />}
	  {error && !review ? <div className="error-banner" role="alert">{error}</div> : null}
      <section className="panel">
        <div className="panel-heading">
          <h2>{initial ? '编辑试题' : '新增试题'}</h2>
          {initial
            ? <Link className="ghost-button" to={`/admin/questions/${initial.questionId}`}>返回详情</Link>
            : <span>支持选择题、填空题、简答题</span>}
        </div>
        <form onSubmit={handleSubmit}>
          {/* 题型、分类与适用阶段 */}
          <div className="q-create-strip">
            <label className="q-create-type-field">
              题型
              {initial ? <span>{typeName}</span> : (
                <select value={questionTypeId} onChange={(event) => setQuestionTypeId(Number(event.target.value))}>
                  {QUESTION_TYPES.map((type) => <option key={type.id} value={type.id}>{type.name}</option>)}
                </select>
              )}
            </label>
            <label>
              题目总分
              <input value={pointsValue} onChange={(event) => setPointsValue(event.target.value)} />
            </label>
			<label>难度<select value={difficulty} onChange={(event) => setDifficulty(event.target.value)}>{!difficulty && <option value="">原难度</option>}{armCategories.difficulties.map((value) => <option key={value}>{value}</option>)}</select></label>

          </div>
		  <div className="q-create-strip">
          <QuestionCatalogFields categoryL1={categoryL1} categoryL2={categoryL2} stageName={stageName}
            onFieldChange={setCategoryL1}
            onPointChange={setCategoryL2} onStageChange={setStageName} />
			<label>三级分类<input value={categoryL3} onChange={(event) => setCategoryL3(event.target.value)} placeholder="一个关键词" /></label>
			<label>出题人<input value={authorName} onChange={(event) => setAuthorName(event.target.value)} /></label>
			<label>来源小组<input value={sourceGroup} onChange={(event) => setSourceGroup(event.target.value)} /></label>

		  </div>

          {/* 题型专属区：随题型变化 */}
          <div className="q-create-zone">
            <div className="q-create-zone-head">
              <strong>当前题型：{typeName}</strong>
              <span>
                {isChoice ? '选项可动态增删' : questionTypeId === 4 ? '空答案用 | 分隔' : ''}
              </span>
            </div>

            {/* 题干与可选图片 */}
            <label className="q-create-field">
              <span>题干</span>
              <textarea
                value={title}
                placeholder="输入题目内容"
                onChange={(event) => setTitle(event.target.value)}
              />
            </label>
            <div className="q-create-field">
              <label htmlFor="question-title-image"><span>题干图片</span></label>
              <div className="q-create-file">
                <input
                  id="question-title-image"
                  type="file"
                  accept=".jpg,.jpeg,.png,image/jpeg,image/png"
                  disabled={uploading !== null}
                  onChange={(event) => {
                    const file = event.target.files?.[0];
                    if (file) {
                      void uploadImage(file, 'title');
                    }
                    event.currentTarget.value = '';
                  }}
                />
                {uploading === 'title' ? <span role="status">正在上传题干图片…</span> : null}
                {titleImg ? <QuestionImagePreview path={titleImg} label="题干图片" onRemove={() => setTitleImg('')} /> : null}
              </div>
            </div>

            {/* 1 单选 / 2 多选：动态选项区 */}
            {isChoice ? (
              <>
				<label className="q-create-field"><span>选择方式</span><select disabled={!!initial} value={multiChoice ? 'multiple' : 'single'} onChange={(event) => { setMultiChoice(event.target.value === 'multiple'); setAnswer(''); }}><option value="single">单选</option><option value="multiple">多选</option></select></label>
                {!initial && <>
				<label className="q-create-field"><span>批量识别题目</span><textarea value={pastedChoice} onChange={(event) => setPastedChoice(event.target.value)} placeholder={'粘贴题干、独立成行的 A. / B. 选项；可继续写“答案：B”和“解析：…”'} /></label>
				<button type="button" className="ghost-button" onClick={() => { const parsed = parseChoiceStem(pastedChoice); const keys = Object.keys(parsed.options); if (keys.length < 2) { setError('至少需要两项 A. / B. 格式的选项'); return; } if (parsed.answer && (!/^[A-Z]+$/.test(parsed.answer) || [...parsed.answer].some((letter) => !keys.includes(letter)))) { setError('答案必须是已识别选项的字母'); return; } setTitle(parsed.title); setOptionKeys(keys); setOptions(parsed.options); setAnswer(parsed.answer); setMultiChoice(parsed.answer.length > 1); if (parsed.analysis) setAnalysis(parsed.analysis); setError(''); }}>识别题干、选项、答案与解析</button>
                </>}
                {optionKeys.map((key) => (
                  <div className="q-create-row" key={key}>
                    <span className="q-create-opt-badge">{key}</span>
                    <div className="q-create-row-main">
                      <input
                        className="q-create-row-input"
                        placeholder={`选项 ${key}`}
                        value={options[key] ?? ''}
                        onChange={(event) => setOptions((current) => ({ ...current, [key]: event.target.value }))}
                      />
                      <div className="q-create-row-file">
                        <input
                          type="file"
                          accept=".jpg,.jpeg,.png,image/jpeg,image/png"
                          aria-label={`选项 ${key} 图片`}
                          disabled={uploading !== null}
                          onChange={(event) => {
                            const file = event.target.files?.[0];
                            if (file) {
                              void uploadImage(file, key);
                            }
                            event.currentTarget.value = '';
                          }}
                        />
                        {uploading === key ? <span role="status">正在上传选项图片…</span> : null}
                        {optionImgs[key] ? <QuestionImagePreview path={optionImgs[key]} label={`选项 ${key} 图片`}
                          onRemove={() => setOptionImgs((current) => ({ ...current, [key]: '' }))} /> : null}
                      </div>
                    </div>
                    <div className="q-create-row-answer">
                      {!multiChoice ? (
                        <label>
                          <input
                            type="radio"
                            name="q-create-single-answer"
                            checked={answer === key}
                            value={key}
                            onChange={(event) => setAnswer(event.target.value)}
                          />
                          设为答案
                        </label>
                      ) : (
                        <label>
                          <input
                            type="checkbox"
                            checked={answer.includes(key)}
                            onChange={() => toggleMultiOption(key)}
                          />
                          勾选为答案
                        </label>
                      )}
                    </div>
                    <button type="button" className="q-create-btn-del" onClick={() => removeOption(key)}>
                      🗑 删除
                    </button>
                  </div>
                ))}
                <div className="q-create-actions">
                  <button type="button" className="q-create-btn-add" onClick={addOption}>
                    ➕ 选项
                  </button>
                  <span className="q-create-hint">
                    {!multiChoice ? '单选答案选择一个字母' : '多选答案勾选多个字母（保存为连写，如 ABD）'}
                  </span>
                </div>
              </>
            ) : null}

            {/* 4 填空：动态空位 */}
            {questionTypeId === 4 ? (
              <>
                {fillBlanks.map((blank, index) => (
                  <div className="q-create-row" key={index}>
                    <span className="q-create-num-badge">{index + 1}</span>
                    <div className="q-create-row-main">
                      <input
                        className="q-create-row-input"
                        placeholder={`第 ${index + 1} 空参考答案`}
                        value={blank}
                        onChange={(event) => updateFillBlank(index, event.target.value)}
                      />
                    </div>
                    <button type="button" className="q-create-btn-del" onClick={() => removeFillBlank(index)}>
                      🗑 删除
                    </button>
                  </div>
                ))}
                <div className="q-create-actions">
                  <button type="button" className="q-create-btn-add" onClick={addFillBlank}>
                    ➕ 填空
                  </button>
                  <span className="q-create-hint">保存时多个空答案用 | 连接，如「值1|值2」</span>
                </div>
              </>
            ) : null}

            {/* 5 简答：多行参考答案 */}
            {questionTypeId === 3 ? (
              <label className="q-create-field">
                <span>参考答案</span>
                <select value={answer} onChange={(event) => setAnswer(event.target.value)}>
                  {answer !== '正确' && answer !== '错误' && <option value={answer}>{answer || '请选择'}</option>}
                  <option value="正确">正确</option>
                  <option value="错误">错误</option>
                </select>
              </label>
            ) : null}
            {questionTypeId >= 5 ? (
              <label className="q-create-field">
                <span>参考答案</span>
                <textarea rows={4} value={answer} onChange={(event) => setAnswer(event.target.value)} />
              </label>
            ) : null}

          </div>

          <section className="q-create-zone" style={{marginTop:24}}>
            <h3>答案解析</h3>
            <label className="q-create-field"><span>解析（选填）</span>
              <textarea rows={5} value={analysis} onChange={event=>setAnalysis(event.target.value)} placeholder="说明正确答案的依据、解题步骤或注意事项；与标准答案分开保存" />
            </label>
          </section>
          <div className="q-create-actions" style={{ marginTop: 20 }}>
            <button className="primary-button" type="submit" disabled={uploading !== null || saving}>
              {saving ? initial ? '正在保存…' : '正在查重并保存…' : '保存试题'}
            </button>
          </div>
        </form>
        {message ? <p className="status-note" style={{ marginTop: 16 }}>{message}</p> : null}
      </section>
    </div>
  );
}
