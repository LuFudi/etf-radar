export type Quote = {
  code:string; day:string; opening:number; high:number; low:number; closing:number
  nav:number|null; shares:number|null; adjusted:boolean; volume:number; amount:number
}

export type Market = {
  funds:Record<string,string>; rows:Quote[]; costs:{code:string;cost:number}[]
  status:string; busy:boolean
}

const base:Record<string,number> = {'159915':19859454936,'588000':54998668200}

export function analyze(rows:Quote[], days:string[], threshold:number) {
  const calendar=new Map(days.map((day,i)=>[day,i]))
  const series = rows.map((r,i)=>{
    const prev=rows[i-1]
    const session=calendar.get(r.day)!
    const consecutive=prev && days[session-1]===prev.day
    const before = consecutive ? prev.shares : r.day==='2026-09-21' ? base[r.code] : null
    const delta = before && r.shares && !r.adjusted ? r.shares-before : null
    const flow = delta!==null && r.nav ? delta*r.nav/1e8 : null
    return {...r,session,delta,flow,avg:r.amount/r.volume,large:flow!==null && flow>=threshold}
  })
  return series.map((r,i)=>{
    function window(n:number) {
      const slice=series.slice(Math.max(0,i+1-n),i+1)
      if(slice.length<n || r.session-slice[0].session!==n-1 || slice.some(d=>d.flow===null)) return {net:null,price:null,count:null}
      const hits=slice.filter(d=>d.large)
      const quantity=hits.reduce((t,d)=>t+d.delta!,0)
      return {
        net:slice.reduce((t,d)=>t+d.flow!,0),
        price:quantity ? hits.reduce((t,d)=>t+d.delta!*d.avg,0)/quantity : null,
        count:hits.length
      }
    }
    return {...r,short:window(5),long:window(40),net3:window(3).net,net10:window(10).net}
  })
}
export type Point=ReturnType<typeof analyze>[number]

// 收盘净申购最早次日盘前可知；为避免预知份额发布时间，以再下一交易日开盘为模拟买点。
export function backtest(series:Point[],gap:number,hold:number) {
  const trades=[]
  let next=0
  for(let i=0;i+hold+1<series.length;i++) {
    const day=series[i]
    if(i<next || !day.long.price || day.closing>day.long.price*(1-gap/100)) continue
    const period=series.slice(i+2,i+2+hold)
    if(period.at(-1)!.session!==day.session+hold+1) continue
    if(period.some(d=>d.flow===null || d.adjusted)) continue
    const entry=period[0].opening
    const result=period.at(-1)!.closing/entry-1
    const worst=Math.min(...period.map(d=>d.low))/entry-1
    trades.push({day:day.day,entry:period[0].day,exit:period.at(-1)!.day,result,worst})
    next=i+hold+1
  }
  return trades
}
