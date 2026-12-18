import { useQuestionCatalog } from '../questionCatalog';

interface Props {
  categoryL1: string;
  categoryL2: string;
  stageName: string;
  onFieldChange: (value: string) => void;
  onPointChange: (value: string) => void;
  onStageChange: (value: string) => void;
}

function options(values: string[], current: string) {
  return <>
    <option value="">请选择</option>
    {current && !values.includes(current) && <option value={current} disabled>{current}</option>}
    {values.map(value => <option key={value}>{value}</option>)}
  </>;
}

export function QuestionCatalogFields({
  categoryL1, categoryL2, stageName, onFieldChange, onPointChange, onStageChange,
}: Props) {
  const { catalog, error } = useQuestionCatalog();
  const fields = catalog?.fields.filter(item => item.state) ?? [];
  const points = catalog?.sharedPoints.filter(item => item.state === 1 && !item.stateConflict) ?? [];
  const stages = catalog?.stages.filter(item => item.state === 1) ?? [];

  return <>
    <label>一级分类
      <select value={categoryL1} disabled={!catalog} onChange={event => onFieldChange(event.target.value)}>
        {options(fields.map(item => item.fieldName), categoryL1)}
      </select>
    </label>
    <label>二级分类
      <select value={categoryL2} disabled={!catalog} onChange={event => onPointChange(event.target.value)}>
        {options(points.map(item => item.pointName), categoryL2)}
      </select>
    </label>
    <label>适用阶段
      <select value={stageName} disabled={!catalog} onChange={event => onStageChange(event.target.value)}>
        {options(stages.map(item => item.stageName), stageName)}
      </select>
    </label>
    {error && <div className="error-banner" role="alert">{error}</div>}
  </>;
}
