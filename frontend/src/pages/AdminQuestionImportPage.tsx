import { ChangeEvent, useState } from 'react';
import { Link } from 'react-router-dom';
import { reviewQuestionFile, uploadQuestionFile } from '../api';
import type { DuplicateReview, ReviewChoices } from '../api';
import { BatchReview } from '../components/QuestionDuplicateReview';
import { useQuestionCatalog } from '../questionCatalog';

function LegacyCategory({select}: {select: (id: number) => void}) {
  const {catalog,error} = useQuestionCatalog();
  return <label className="q-import-field">旧版模板归属分类
    <select defaultValue="" onChange={e => select(Number(e.target.value))}>
      <option value="">请选择一级分类</option>
      {catalog?.fields.filter(f => f.state).map(f => <option key={f.fieldId} value={f.fieldId}>{f.fieldName}</option>)}
    </select>{error}
  </label>;
}

export function AdminQuestionImportPage() {
  const [completed, setCompleted] = useState(false);
  const [onlyText, setOnlyText] = useState(false);
  const [file, setFile] = useState<File | null>(null);
  const [serverPath, setServerPath] = useState('');
  const [uploading, setUploading] = useState(false);
  const [importing, setImporting] = useState(false);
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  const [review, setReview] = useState<DuplicateReview | null>(null);
  const [legacyField,setLegacyField] = useState<number | null>(null);

  const handleFileChange = async (event: ChangeEvent<HTMLInputElement>) => {
    const nextFile = event.target.files?.[0] || null;
    setFile(nextFile);
    setLegacyField(null);
    setCompleted(false);
    setServerPath('');
    setError('');
    setMessage('');
    if (!nextFile) {
      return;
    }
    if (!/\.(xls|xlsx)$/i.test(nextFile.name)) {
      setError('请选择 xls 或 xlsx 格式的文件');
      event.target.value = '';
      setFile(null);
      return;
    }
    if (nextFile.size > 20 * 1024 * 1024) {
      setError('文件不能超过 20M');
      event.target.value = '';
      setFile(null);
      return;
    }
    setUploading(true);
    try {
      const path = await uploadQuestionFile(nextFile);
      setServerPath(path);
      setMessage(`文件已上传：${nextFile.name}`);
    } catch (requestError) {
      setError(requestError instanceof Error ? requestError.message : '文件上传失败');
      setFile(null);
    } finally {
      setUploading(false);
    }
  };

  const handleCheck = async (decisions?: ReviewChoices) => {
    if (uploading || importing || completed) return;
    setError('');
    setMessage('');
    if (!serverPath) {
      setError('请先选择并上传题目文件');
      return;
    }
    setImporting(true);
    try {
      const response = await reviewQuestionFile(legacyField ?? 0, serverPath, !onlyText, review?.token, decisions);
      if (response.result === 'review' && response.object) {
        setReview(response.object);
        setError(response.messageInfo || '');
      } else if (response.result === 'success') {
        setReview(null);
        setMessage(response.messageInfo || '导入成功');
        setCompleted(true);
      } else {
        if (response.messageInfo?.includes('旧版模板须指定归属分类')) setLegacyField(0);
        setError(response.messageInfo || response.result || '导入失败');
      }
    } catch (requestError) {
      setError(requestError instanceof Error ? requestError.message : '导入失败');
    } finally {
      setImporting(false);
    }
  };

  if (review) return <div className="page-stack">
    {error && <div className="error-banner" role="alert">{error}</div>}
    <BatchReview key={review.token} review={review} file={file?.name || ''} busy={importing}
      back={() => { setReview(null); setError(''); if (legacyField) setLegacyField(0); }}
      save={choices => void handleCheck(choices)}/>
  </div>;

  return (
    <div className="page-stack">
      <section className="panel">
        <div className="panel-heading">
          <h2>导入试题</h2>
          <div className="q-import-actions">
            <a className="ghost-button" href="/api/app/admin/question-template" download>
              下载模板
            </a>
            <Link className="ghost-button" to="/admin/questions">
              返回试题列表
            </Link>
          </div>
        </div>

        <ol className="q-import-steps">
          <li>
            <span>1</span>
            <div>
              <b>下载模板</b>
              <p>“题目数据”工作表第 1 行是表头。请从第 2 行填写，核对后选择“可导入”。</p>
            </div>
          </li>
          <li>
            <span>2</span>
            <div>
              <b>填写分类并上传</b>
              <p>先在题库目录创建并启用一级、二级分类和适用阶段，再按表格填写并上传 xls / xlsx 文件（≤ 20 MB）。</p>
            </div>
          </li>
          <li>
            <span>3</span>
            <div>
              <b>查重并确认导入</b>
              <p>与题库和同一文件中的题目比对。核对相似题后统一写入，任一行出错则整批回滚。</p>
            </div>
          </li>
        </ol>

        <form className="q-import-form" onSubmit={event => { event.preventDefault(); void handleCheck(); }}>
          <label className="q-import-field">
            <span className="q-import-label">导入文件</span>
            <span className="q-import-file-wrap">
              <span className={`q-import-file-filename${file ? ' has-file' : ''}`}>
                {file ? file.name : '请选择 xls / xlsx 文件'}
              </span>
              <span className="q-import-file-browse">选择文件</span>
              <input
                className="q-import-file"
                type="file"
                accept=".xls,.xlsx"
                disabled={uploading || importing}
                onChange={(event) => void handleFileChange(event)}
              />
            </span>
          </label>

          <div>
          <label>
            <input type="checkbox" checked={onlyText} onChange={event => setOnlyText(event.target.checked)}
              disabled={uploading || importing || completed} /> 仅导入文字，跳过题干图片
          </label>

          {legacyField !== null && !completed && <LegacyCategory select={setLegacyField}/>}
          </div>
          <div className="q-import-form-action">
            <button className="primary-button" type="submit" disabled={uploading || importing || completed || !serverPath}>
              {completed ? '已处理' : importing ? '正在查重…' : uploading ? '上传中…' : '开始查重'}
            </button>
          </div>
        </form>
      </section>

      {error ? <div className="error-banner" role="alert">{error}</div> : null}
      {message ? <div className="q-import-msg ok" role="status">{message}{completed && <> · <Link to="/admin/questions">查看试题列表 →</Link></>}</div> : null}

      <section className="panel">
        <div className="panel-heading">
          <h2>导入要求</h2>
          <span>先决条件</span>
        </div>

        <div className="q-import-status">
          <div>
            <b>本地文件</b>
            <span title={file?.name}>{file?.name || '未选择'}</span>
          </div>
          <div>
            <b>上传状态</b>
            <span>{uploading ? '正在上传' : serverPath ? '已上传' : '待上传'}</span>
          </div>
          <div>
            <b>导入状态</b>
            <span>{completed ? '已处理' : importing ? '正在查重' : serverPath ? '待查重' : '未导入'}</span>
          </div>
        </div>

        <ul className="q-import-notes">
          <li>文本相似度超过 85% 时显示最相似的一题。无图片且内容、答案和相关信息均一致的题目默认跳过，可在确认前改选。图片不参与计算。</li>
          <li>一级、二级分类和适用阶段须在<Link to="/admin/question-catalog">题库目录</Link>提前创建并启用。二级分类为所有一级题库共用目录，只需创建一次；表格中选择已启用的一级分类和二级分类。</li>
          <li>题干图片选填。新版 .xlsx 文件中，每题可在本行“题干图片”格上方嵌入一张 PNG 或 JPEG，图片须完整放在该格内。单图限 8 MB 和 1600 万像素，每批最多 50 张、共 20 MB。</li>
          <li>仅导入状态为“可导入”的行；“待补充”“不导入”和空状态跳过。任一可导入行校验失败则整批回滚。</li>
          <li>选择题的选项在题干格里各占一行，以 A.、B. 等开头。标准答案填 B 或 AC。</li>
          <li>分列填写时，在标准答案（D 列）填答案，在解析（E 列）选填解析。</li>
          <li>也可在标准答案（D 列）同一格内先写“答案：B”，另起一行写“解析：……”。解析（E 列）留空时使用同格解析，有内容时以该列为准。</li>
          <li>每道题在「题目总分」列填写 1 到 1000 的整数。旧模板也需要明确的数字总分。</li>
          <li>填空题在题干中用全角（）或连续下划线 _______ 标记空位。多个答案按题干顺序用 | 分隔。</li>
          <li>模板中的「难度」列会同步保存到题目难度字段。</li>
          <li>文件必须是 xls 或 xlsx 格式，且大小不超过 20M。</li>
        </ul>
      </section>
    </div>
  );
}
