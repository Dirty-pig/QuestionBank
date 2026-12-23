export interface AssemblyScope { field: string; points: string[] }
export type AssemblyRatioMode = 'type' | 'stage' | 'bank';
export interface AssemblyStage { id: number; name: string }
export interface AssemblyConfig {
  name: string; total: number; passPoint: number; duration: number; paperType: string;
  ratios: number[]; scopes: AssemblyScope[];
  ratioMode?: AssemblyRatioMode; quotas?: Array<{ key: string; ratio: number }>; scaledScore?: boolean; aiGrading?: boolean;
}
export interface AssemblyItem {
  question: { questionId: number; questionTypeId: number; questionPoint: number; answer: string;
    analysis?: string; fieldName: string; pointName: string; referenceName?: string };
  body: { title: string; titleImg?: string; choiceList?: Record<string, string>; choiceImgList?: Record<string, string> };
  fingerprint: string;
  ratioGroup?: string | null;
}
export interface AssemblyPreview {
  generationId: string; revision: number; config: AssemblyConfig; items: AssemblyItem[];
  stats: Array<{ name: string; targetScore: number; actualScore: number; targetRatio: number; actualRatio: number; count: number }>;
  actualTotal: number; canSave: boolean; canForceSave: boolean; code: string; messageInfo: string; excludedCount: number; candidateCounts: number[];
}
export interface AssemblyCategory { name: string; amount: number; points: Array<{ name: string; amount: number }> }
export interface AssemblyCandidates { items: AssemblyItem[]; total: number; page: number }
export const assemblyNames = ['选择题', '填空题', '简答题'];
export const scoreText = (value: number) => Number(value.toFixed(2)).toString();

/** Keep the saved legacy question layout while removing active markup in read-only previews. */
export function sanitizePaperPreview(html: string) {
  const root = new DOMParser().parseFromString(html, 'text/html').body;
  root.querySelectorAll('script,style,iframe,object,embed,svg,math,link,meta,base').forEach(el => el.remove());
  root.querySelectorAll('*').forEach(el => {
    for (const attribute of Array.from(el.attributes)) {
      if (!['class', 'src', 'alt', 'type', 'value', 'checked', 'colspan', 'rowspan', 'disabled'].includes(attribute.name)) el.removeAttribute(attribute.name);
    }
    if (el.hasAttribute('src')) {
      const value = el.getAttribute('src') || '';
      if (!(/^https?:\/\//i.test(value) || (value.startsWith('/') && !value.startsWith('//')))) el.removeAttribute('src');
    }
  });
  return root.innerHTML;
}
