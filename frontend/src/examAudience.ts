export interface AudienceMember {id:number;name:string;username:string;stageId:number;enabled:boolean;started:boolean}
export interface MemberStage {id:number;name:string}
export interface Audience {paperId:number;name:string;status:number;configured:boolean;version:number;members:AudienceMember[];stages:MemberStage[]}
export interface Candidates {items:AudienceMember[];total:number;page:number;pageSize:number}
async function call<T>(path:string,init?:RequestInit):Promise<T> {
  const response=await fetch(`${(import.meta.env.VITE_API_BASE_URL || '').replace(/\/$/,'')}/api/app/admin${path}`,{credentials:'include',...init});
  const value=await response.json();
  if(!response.ok || value.result==='error')throw new Error(value.messageInfo || '考试成员请求失败');
  return value;
}
export const fetchAudience=(id:number,signal?:AbortSignal)=>call<Audience>(`/exam-papers/${id}/audience`,{signal});
export function fetchCandidates(stageId:number, search:string, group:string, page:number, all=false, signal?:AbortSignal) {
  const params = new URLSearchParams({stageId:String(stageId), search, page:String(page), all:String(all)});
  if (group === 'unassigned') params.set('unassigned', 'true');
  else if (group.startsWith('group:')) params.set('department', group.slice(6));
  return call<Candidates>(`/exam-candidates?${params}`, {signal});
}
export const saveAudience=(id:number,version:number,memberIds:number[],publish:boolean)=>call<{result:string}>(`/exam-papers/${id}/${publish?'publish':'audience'}`,{method:publish?'POST':'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify({version,memberIds})});
export const fetchMemberStages=()=>call<{stages:MemberStage[];assignments:Array<{userId:number;stageId:number}>}>('/member-stages');
