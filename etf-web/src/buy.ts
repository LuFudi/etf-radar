import type {Point} from './market'

export type Rule = { mode:'amount'|'ratio'|'rank'; value:number }
export type Alert = { price?:number; discount?:number; rule:Rule }
export type Fund = { code:string; name:string; points:Point[]; cost?:number }

export const ranges = [5,20,40,60,120,0,-10,-20]
export const rangeLabel = (n:number) => n>0 ? '近 '+n+' 日' : n<0 ? '最近 '+(-n)+' 次' : '全部历史'
export const percent = (v?:number|null) => v==null ? '—' : (v*100).toFixed(2)+'%'
export const price = (v?:number|null) => v==null ? '—' : v.toFixed(4)
export const amount = (v?:number|null) => v==null ? '—' : (v>0?'+':'')+v.toFixed(2)
export const diff = (a:number,b?:number|null) => b ? percent(a/b-1) : '—'

function qualifies(rows:Point[],i:number,rule:Rule,afterAdjustment:number) {
  const r=rows[i]
  if (!r.flow || r.flow<=0) return false
  if (rule.mode==='amount') return r.flow>=rule.value
  if (rule.mode==='ratio') return r.delta!*100 >= (r.shares!-r.delta!)*rule.value
  // 只取此前 60 个交易日的正净申购，至少 10 个观测值。
  const prior=rows.slice(Math.max(afterAdjustment,i-60),i)
    .filter(p=>p.session>=r.session-60)
    .map(p=>p.flow).filter((v):v is number=>v!==null && v>0)
  return prior.length>=10 && prior.filter(v=>v<=r.flow!).length*100>=prior.length*rule.value
}

export function events(points:Point[],rule:Rule,range:number) {
  const end=points.findLastIndex(p=>p.flow!==null)
  const afterAdjustment=points.findLastIndex(p=>p.adjusted)+1
  const start=range>0 && end>=0
    ? Math.max(afterAdjustment,points.findIndex(p=>p.session>points[end].session-range))
    : afterAdjustment
  const window=points.slice(start,end+1)
  const indexes=window.flatMap((_,i)=>qualifies(points,start+i,rule,afterAdjustment)?[start+i]:[])
  const ids=range<0?indexes.slice(range):indexes
  const hits=ids.map(i=>points[i])
  const shares=hits.reduce((s,d)=>s+d.delta!,0)
  const weighted=hits.reduce((s,d)=>s+d.delta!*d.avg,0)
  const biggest=hits.toSorted((a,b)=>b.flow!-a.flow!)[0]
  const last=points.at(-1)
  const latest=hits.at(-1)
  const coverage=window.filter(p=>p.flow!==null).length
  const above=(target:number)=>shares && target>0
    ? hits.reduce((s,d)=>s+(d.avg>target?d.delta!:0),0)/shares : null
  return {ids,hits,latest,biggest,last,end,coverage,above,first:window[0]?.day,
    asOf:points[end]?.day,average:shares?weighted/shares:null}
}

export function follow(points:Point[],sample:ReturnType<typeof events>) {
  return sample.ids.map((i,k)=>{
    const hit=points[i]
    // 首次跌破和首次再申购只在连续行情内确认，不能越过缺口。
    const gap=points.findIndex((d,j)=>j>i && d.session-hit.session!==j-i)
    const through=gap<0?points.length:gap
    const next=points.slice(i+1,through)
    const subsequent=points.slice(i+1,sample.end+1)
    const net=subsequent.length && subsequent.every(d=>d.flow!==null)
      ? subsequent.reduce((s,d)=>s+d.flow!,0) : null
    const below=next.find(d=>d.closing<hit.avg)
    let state=gap>=0?'行情不全':'未跌破'
    if(below){
      const again=sample.ids.slice(k+1).find(j=>j<through && points[j].session>below.session)
      if(again!=null) state=points[again].day
      else if(gap<0) state=below.session>=points[sample.end].session || net===null ? '待观察' : '尚未出现'
    }
    return {hit,net,state,below:below?.day,
      worst:gap<0 && next.length?Math.min(0,Math.min(...next.map(d=>d.low))/hit.avg-1):null}
  }).reverse()
}

export function outcomes(points:Point[],ids:number[],n:number) {
  const samples:{return:number;low:number}[]=[]
  let incomplete=0
  for(const i of ids){
    const due=points[i].session+n
    if(points.at(-1)!.session<due) continue
    const rows=points.slice(i+1,i+n+1)
    if(rows.length!==n || rows[n-1].session!==due){
      incomplete++
      continue
    }
    if(rows.some(r=>r.adjusted)) continue
    const ref=points[i].avg
    samples.push({return:rows[n-1].closing/ref-1,low:Math.min(...rows.map(r=>r.low))/ref-1})
  }
  const count=samples.length
  const returns=samples.map(r=>r.return).sort((a,b)=>a-b)
  const median=count ? (returns[Math.floor((count-1)/2)]+returns[Math.floor(count/2)])/2 : null
  return {n,count,incomplete,median,up:count?samples.filter(d=>d.return>0).length/count:null,
    below:(v:number)=>count?samples.filter(d=>d.low< -v-1e-10).length/count:null,
    worst:count?Math.min(0,...samples.map(d=>d.low)):null}
}

export function distribution(hits:Point[]){
  if(!hits.length) return []
  const low=Math.min(...hits.map(r=>r.avg))
  const high=Math.max(...hits.map(r=>r.avg))
  const step=[1,2,5,10,20,50,100,200,500,1000,2000,5000].find(s=>s>=Math.max((high-low)*1000/7,low*20))??10000
  const start=Math.floor(low*1000/step)*step
  const bins=[]
  for(let a=start;a<=high*1000;a+=step){
    const items=hits.filter(d=>d.avg*1000>=a && d.avg*1000<a+step)
    const total=items.reduce((s,d)=>s+d.flow!,0)
    bins.push({min:a/1000,max:(a+step)/1000,total})
  }
  return bins.reverse()
}

export function simulate(target:number,units:number,cost:number,cash:number) {
  if(!(target>0 && cash>0 && units>=0 && Number.isInteger(units) && (!units || cost>0))) return null
  const ticks=Math.round(target*1000)
  if(!ticks || Math.abs(ticks-target*1000)>1e-7) return null
  const cents=Math.round(cash*100)
  if(!Number.isSafeInteger(cents) || cents/100!==cash) return null
  const added=Math.floor(cents/(ticks*10))*100
  if(!added) return null
  const spend=added*ticks/1000
  const shares=units+added
  const average=(units*cost+spend)/shares
  return {added,spend,shares,average,recover:Math.max(0,average/target-1),
    loss:(drop:number)=>target*shares*drop}
}

export function triggered(fund:Fund,alert?:Alert) {
  const last=fund.points.at(-1)
  if(!last||!alert) return ''
  const reasons=[]
  if(alert.price && last.closing<=alert.price) reasons.push('收盘价 ≤ '+alert.price.toFixed(3))
  if(alert.discount){
    const recent=events(fund.points,alert.rule,-10).latest
    if(recent){
      const limit=recent.avg*(1-alert.discount/100)
      if(last.closing<=limit+Number.EPSILON*recent.avg*2)
        reasons.push('低于 '+recent.day+' 大额日均价至少 '+alert.discount+'%')
    }
  }
  return reasons.join(' · ')
}
