export const armCategories = {
  level1: ['通识', 'ARM', '服务器', '工业', '信创', 'HG_WS'],
  level2: ['电子基础知识', '行业基础知识', '知识拓展', '工作流程/方法', '电路设计', '测试'],
  stages: ['两周', '一个月', '两个月', '三个月', '半年', '一年', '两年', '三年及以上'],
  difficulties: ['简单', '中等', '困难'],
} as const;

export function parseChoiceStem(value: string) {
  const lines = value.split(/\r?\n/);
  const options: Record<string, string> = {};
  const title: string[] = [];
  const firstOptionIndex = lines.findIndex((line) => /^\s*[A-Z][.．、)]\s*.+/.test(line));
  const labeledAnswerIndex = lines.findIndex((line) => /^\s*(?:正确答案|答案)\s*[:：]/.test(line));
  const bareAnswerIndex = lines.findIndex((line, index) => index > firstOptionIndex && /^\s*[A-Z](?:[、,，\s]*[A-Z])*\s*$/.test(line));
  const answerIndex = labeledAnswerIndex >= 0 ? labeledAnswerIndex : bareAnswerIndex;
  const analysisIndex = lines.findIndex((line) => /^\s*解析\s*[:：]/.test(line));
  const end = Math.min(...[answerIndex, analysisIndex].filter((index) => index >= 0), lines.length);
  for (const line of lines.slice(0, end)) {
    const match = line.match(/^\s*([A-Z])[.．、)]\s*(.+)\s*$/);
    if (match) options[match[1]] = match[2].trim();
    else if (!Object.keys(options).length) title.push(line);
  }
  const answerLine = answerIndex >= 0 ? lines[answerIndex].replace(/^\s*(?:正确答案|答案)\s*[:：]\s*/, '') : '';
  const answer = answerLine.replace(/[、,，\s]/g, '').toUpperCase();
  const analysis = analysisIndex >= 0
    ? [lines[analysisIndex].replace(/^\s*解析\s*[:：]\s*/, ''), ...lines.slice(analysisIndex + 1)].join('\n').trim()
    : '';
  return { title: title.join('\n').trim(), options, answer, analysis };
}
