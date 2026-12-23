<script setup lang="ts">
import {ref,computed,onMounted,onUnmounted,watch} from 'vue'
import {Radar,Sun,Moon,LogOut,RefreshCw,Check,ArrowRight,Star,ChartCandlestick} from 'lucide-vue-next'
import Graph from './Graph.vue'
import BuyAnalysis from './BuyAnalysis.vue'
import { triggered, type Alert } from './buy'
import {analyze,backtest,type Market} from './market'

const session=ref<{signed:boolean,csrf:string}>()
const buying=ref(location.hash==='#buy')
const updatePage=()=>{buying.value=location.hash==='#buy'}
const alerts=ref<Record<string,Alert>>(JSON.parse(localStorage.getItem('etf.alerts')||'{}'))
function saveAlert(alert?:Alert){
  if(alert) alerts.value[active.value]=alert
  else delete alerts.value[active.value]
  localStorage.setItem('etf.alerts',JSON.stringify(alerts.value))
}
const failed=location.search.includes('error')
const market=ref<Market>({funds:{},rows:[],costs:[],busy:false,status:''})
const active=ref('159915'),tab=ref('资金明细'),night=ref(localStorage.theme!=='day')
const limit=ref(20),range=ref(60),gap=ref(3),hold=ref(10)
const message=ref(''),input=ref(''),saved=ref(false)
const days=computed(()=>[...new Set(market.value.rows.map(r=>r.day))].sort())
const funds=computed(()=>Object.entries(market.value.funds).map(([code,name])=>{
  const points=analyze(market.value.rows.filter(r=>r.code===code),days.value,limit.value)
  const last=points.at(-1)
  const complete=points.findLast(p=>p.flow!==null)
  const prev=points.at(-2)
  const change=last&&prev ? last.closing/prev.closing-1 : null
  const cost=market.value.costs.find(v=>v.code===code)?.cost
  return {code,name,points,last,complete,change,cost}
}).sort((a,b)=>order(a.code)-order(b.code)))
function order(c:string){return ['159915','588000','510300','510050','159338','510500','512100','159531'].indexOf(c)}
const current=computed(()=>funds.value.find(f=>f.code===active.value))
const notices=computed(()=>funds.value.map(f=>({fund:f,reason:triggered(f,alerts.value[f.code])})).filter(v=>v.reason))
const stat=computed(()=>current.value?.complete)
const last=computed(()=>current.value?.last)
const records=computed(()=>current.value?.points.filter(p=>tab.value!=='大额异动'||p.large).reverse()??[])
const trades=computed(()=>backtest(current.value?.points??[],gap.value,hold.value))
const stats=computed(()=>[
  ['近 5 日净申购',amount(stat.value?.short.net),tone(stat.value?.short.net)],
  ['近 40 日净申购',amount(stat.value?.long.net),tone(stat.value?.long.net)],
  ...[stat.value?.short,stat.value?.long].map((w,i)=>[
    (i?'40':'5')+' 日参考价 · '+(w?.count??'—')+' 天',
    w?.price?.toFixed(4)??(w?.count===0?'无样本':'待补齐'),'',
    w?.price&&last.value ? pct(last.value.closing/w.price-1):''
  ])
])
function tone(n?:number|null){return !n?'':n>0?'up':'down'}
function pct(n?:number|null){return n==null?'—':(n>0?'+':'')+(100*n).toFixed(2)+'%'}
function amount(n?:number|null){return n==null?'—':(n>0?'+':'')+n.toFixed(2)+' 亿'}
watch(()=>[active.value,current.value?.cost],()=>{input.value=current.value?.cost?.toString()??'';saved.value=false})
watch(night,v=>localStorage.theme=v?'night':'day')
let timer:number
async function refresh(){
  clearTimeout(timer)
  try{
    const response=await fetch('./api/market')
    if(response.redirected||response.status===401||response.status===403){location.href='./';return}
    market.value=await response.json()
    message.value=''
    timer=window.setTimeout(refresh,market.value.busy?5000:60000)
  }catch{message.value='无法读取数据，请重试'}
}
async function submit(action:string){
  const res=await fetch('./api/'+action,{method:'POST',headers:{'X-CSRF-TOKEN':session.value!.csrf}})
  if(!res.ok||res.redirected){message.value='请求失败，请刷新并重新登录';return}
  await refresh()
  if(action.startsWith('cost')) saved.value=true
}
onMounted(async()=>{
  window.addEventListener('hashchange',updatePage)
  try{
    session.value=await (await fetch('./api/session')).json()
    if(session.value?.signed)await refresh()
  }catch{message.value='无法连接本地服务'}
})
onUnmounted(()=>{clearTimeout(timer);window.removeEventListener('hashchange',updatePage)})
</script>
<template>
<div class="shell" :class="{night}">
  <div class="warning" v-if="message">{{message}}</div>
  <main class="login" v-if="session&&!session.signed">
    <form action="./login" method="post">
      <div class="brand"><Radar/> ETF Radar</div>
      <h1>个人资金看板</h1>
      <input type="hidden" name="_csrf" :value="session.csrf">
      <label>账号<input name="username" value="radar" readonly autocomplete="username"></label>
      <label>密码<input name="password" type="password" required autofocus autocomplete="current-password"></label>
      <span v-if="failed" class="up">密码错误，请重新输入</span>
      <button class="primary">登录 <ArrowRight/></button>
    </form>
  </main>
  <template v-else-if="session">
    <header>
      <div class="brand"><Radar/> ETF Radar</div>
      <nav class="pages">
        <a href="#market" :class="{selected:!buying}">资金监控</a>
        <a href="#buy" :class="{selected:buying}">买入分析</a>
      </nav>
      <div class="space"/>
      <small class="state">{{market.status}}</small>
      <button title="同步数据" :disabled="market.busy" @click="submit('sync')"><RefreshCw :class="{spin:market.busy}"/></button>
      <button title="切换明暗主题" @click="night=!night"><Sun v-if="night"/><Moon v-else/></button>
      <form action="./logout" method="post"><input type="hidden" name="_csrf" :value="session.csrf"><button title="退出登录"><LogOut/></button></form>
    </header>
    <div v-if="notices.length" class="notices">
      <a v-for="{fund,reason} in notices" :key="fund.code" href="#buy" @click="active=fund.code">
        <b>{{fund.name}} · 价格提醒</b> {{fund.last?.day}}　{{reason}}
      </a>
    </div>
    <div class="work">
      <aside>
        <h3>宽基观察 <small>{{funds.length}} 只</small></h3>
        <div class="columns"><span>基金</span><span>收盘价</span><span>净申购 / 亿</span></div>
        <button v-for="f in funds" :key="f.code" class="symbol" :class="{selected:f.code===active}" @click="active=f.code">
          <span>{{f.name}}<small>{{f.code}} <Star v-if="order(f.code)<2"/></small></span>
          <span>{{f.last?.closing.toFixed(3)??'—'}}<small :class="tone(f.change)">{{pct(f.change)}}</small></span>
          <span :class="tone(f.complete?.flow)">{{amount(f.complete?.flow).replace(' 亿','')}}<small>{{f.complete?.day.slice(5)??'待补'}}</small></span>
        </button>
      </aside>
      <main v-if="current&&last">
        <section class="quote">
          <div>
            <div class="row"><h1>{{current.name}}</h1><small>{{active}}</small></div>
            <div class="row" :class="tone(current.change)"><strong>{{last.closing.toFixed(3)}}</strong>{{pct(current.change)}}</div>
          </div>
          <div class="dates">行情 {{last.day}}<br>资金 {{stat?.day??'待补齐'}}</div>
          <div class="space"/>
          <form class="cost" @submit.prevent="submit('cost?code='+active+'&cost='+encodeURIComponent(input))">
            <small>我的持仓均价 {{current.cost?pct(last.closing/current.cost-1):''}}</small>
            <div class="row"><input type="number" step="0.0001" min="0.0001" max="999999.9999" placeholder="未录入" v-model="input" @input="saved=false">
            <button :title="input?'保存均价':'清除均价'"><Check/>{{saved?'已保存':'保存'}}</button></div>
          </form>
        </section>
        <BuyAnalysis v-if="buying" :fund="current" :funds="funds" :alert="alerts[active]" @save="saveAlert"/>
        <template v-else>
        <section class="metrics">
          <div v-for="s in stats" :key="s[0]"><small>{{s[0]}}</small><b :class="s[2]">{{s[1]}}</b> <small>{{s[3]}}</small></div>
        </section>
        <section>
          <div class="row tools"><ChartCandlestick/><b>日 K</b><span class="gold">5 日</span><span class="blue">40 日</span><span v-if="current.cost" class="violet">持仓</span>
            <div class="space"/><select v-model="range" title="图表范围"><option v-for="n in [20,40,60,90]" :value="n">近 {{n}} 日</option></select>
            <select v-model="limit" title="单日净申购门槛"><option v-for="n in [5,10,20,30,50]" :value="n">≥ {{n}} 亿</option></select>
          </div>
          <Graph :rows="current.points.slice(-range)" :night="night" :cost="current.cost"/>
          <small>金色圆点：大额日成交均价，大小随净申购额变化。下图：估算净申购（亿元）。参考价不代表特定机构成本。</small>
        </section>
        <section>
          <nav><button v-for="n in ['资金明细','大额异动','宽基对比','历史回测']" :class="{chosen:n===tab}" @click="tab=n">{{n}}</button></nav>
          <div class="scroll" v-if="tab==='宽基对比'">
            <table><thead><tr><th>品种</th><th>资金日期</th><th v-for="n in [1,3,5,10,40]">{{n}} 日</th></tr></thead>
            <tbody><tr v-for="f in funds" @click="active=f.code"><td>{{f.name}}</td><td>{{f.complete?.day}}</td><td v-for="v in [f.complete?.flow,f.complete?.net3,f.complete?.short.net,f.complete?.net10,f.complete?.long.net]" :class="tone(v)">{{amount(v)}}</td></tr></tbody></table>
          </div>
          <template v-else-if="tab==='历史回测'">
            <div class="row tools">低于 40 日参考价<select v-model="gap"><option v-for="n in [0,3,5,8,10]" :value="n">{{n}}%</option></select>
              持有<select v-model="hold"><option v-for="n in [5,10,20,60]" :value="n">{{n}} 日</option></select>
              {{trades.length}} 笔
            </div>
            <small>样本 {{current.points[0]?.day}} 至 {{last.day}} · 信号后第 2 个交易日开盘入场，到期收盘离场。剔除重叠、缺数和除权区间，未计费用。</small>
            <div class="scroll" v-if="trades.length"><table><thead><tr><th>信号日</th><th>入场</th><th>离场</th><th>收益</th><th>期间最低相对入场</th></tr></thead>
            <tbody><tr v-for="t in trades"><td>{{t.day}}</td><td>{{t.entry}}</td><td>{{t.exit}}</td><td :class="tone(t.result)">{{pct(t.result)}}</td><td>{{pct(t.worst)}}</td></tr></tbody></table></div>
            <p v-else>当前区间没有满足条件且已到期的样本。</p>
          </template>
          <div v-else class="scroll">
            <table><thead><tr><th>交易日</th><th>收盘</th><th>净值</th><th>份额 / 亿</th><th>成交均价</th><th>净申购 / 亿</th></tr></thead>
            <tbody><tr v-for="r in records" :key="r.day"><td>{{r.day}} <i v-if="r.large">大额</i></td><td>{{r.closing.toFixed(3)}}</td><td>{{r.nav?.toFixed(4)??'—'}}</td><td>{{r.shares?(r.shares/1e8).toFixed(2):'—'}}</td><td>{{r.avg.toFixed(4)}}</td><td :class="tone(r.flow)">{{amount(r.flow)}}</td></tr></tbody></table>
            <p v-if="!records.length">当前门槛下暂无大额净申购记录。</p>
          </div>
        </section>
        </template>
      </main>
      <section v-else>暂无行情</section>
    </div>
    <footer>来源：沪深交易所 · 腾讯财经 · 天天基金　 {{market.status}}</footer>
  </template>
</div>
</template>
