import { useEffect, useState } from 'react';
import { fetchQuestionCatalog } from './api';

export type CatalogKind = 'fields' | 'points' | 'stages';
export interface QuestionCatalog {
  fields: Array<{ fieldId: number; fieldName: string; memo: string | null; state: boolean }>;
  points: Array<{ pointId: number; pointName: string; fieldId: number; memo: string | null; state: number }>;
  sharedPoints: Array<{ pointId: number; pointName: string; memo: string | null; state: number; stateConflict: boolean }>;
  stages: Array<{ stageId: number; stageName: string; memo: string | null; state: number; systemStage: boolean }>;
}

export function useQuestionCatalog() {
  const [catalog, setCatalog] = useState<QuestionCatalog | null>(null);
  const [error, setError] = useState('');
  useEffect(() => {
    const controller = new AbortController();
    fetchQuestionCatalog(controller.signal)
      .then(setCatalog)
      .catch((err: unknown) => {
        if (!controller.signal.aborted) setError(err instanceof Error ? err.message : '题库目录加载失败');
      });
    return () => controller.abort();
  }, []);
  return { catalog, error };
}
