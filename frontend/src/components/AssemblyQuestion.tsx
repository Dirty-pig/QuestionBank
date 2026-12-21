import type { AssemblyItem } from '../paperAssembly';

function imageUrl(value?: string) {
  if (!value) return undefined;
  if (value.startsWith('/') && !value.startsWith('//')) return value;
  return /^https?:\/\//i.test(value) ? value : undefined;
}

/** Body markup is sanitized by the assembly API; answers stay plain text. */
export function AssemblyQuestion({ item }: { item: AssemblyItem }) {
  return <div className="assembly-question-body">
    <div dangerouslySetInnerHTML={{ __html: item.body.title }} />
    {imageUrl(item.body.titleImg) && <img src={imageUrl(item.body.titleImg)} alt="题干附图" />}
    {item.body.choiceList && <ul className="assembly-options">{Object.entries(item.body.choiceList).map(([key, value]) =>
      <li key={key}><strong>{key}.</strong> <span dangerouslySetInnerHTML={{ __html: value }} />
        {imageUrl(item.body.choiceImgList?.[key]) && <img src={imageUrl(item.body.choiceImgList?.[key])} alt={`选项 ${key} 附图`} />}
      </li>)}</ul>}
    <details><summary>查看参考答案与解析</summary><p>参考答案：{item.question.answer}</p>
      <p>解析：{item.question.analysis || '暂无解析'}</p>
      {item.question.referenceName && <p>出处：{item.question.referenceName}</p>}
    </details>
  </div>;
}
