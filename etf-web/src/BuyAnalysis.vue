<script setup lang="ts">
import {computed,ref,watch} from 'vue'
import {Bell, BellOff, Calculator, ChartBar, RotateCcw, Check} from 'lucide-vue-next'
import {events,follow,outcomes,distribution,simulate,ranges,rangeLabel,percent,diff,price,amount,type Rule,type Fund,type Alert} from './buy'

const props=defineProps<{fund:Fund;funds:Fund[];alert?:Alert}>()
const emit=defineEmits<{save:[alert?:Alert]}>()
const filters={
  amount:{name:'净申购金额',values:[5,10,20,30,50,100],unit:'亿元'},
  ratio:{name:'份额增幅',values:[0.5,1,2,3,5,10],unit:'%'},
  rank:{name:'历史百分位',values:[70,80,90,95,99],unit:'%'}
}
const rule=ref<Rule>({mode:'amount',value:20})
const range=ref(40)
const tab=ref('入场追踪')
const current=computed(()=>props.fund.points.at(-1)!.closing)
const sample=computed(()=>events(props.fund.points,rule.value,range.value))
const rows=computed(()=>follow(props.fund.points,sample.value))
const bins=computed(()=>distribution(sample.value.hits))
const max=computed(()=>Math.max(1,...bins.value.map(b=>b.total)))
const history=computed(()=>[5,10,20].map(n=>outcomes(props.fund.points,sample.value.ids,n)))
const pair=computed(()=>props.funds.filter(f=>['159915','588000'].includes(f.code)).map(f=>{
  const s=events(f.points,rule.value,range.value)
  const r=s.last
  const latest=s.latest
  const past=follow(f.points,s)
  const broken=past.filter(e=>e.below).sort((a,b)=>b.below!.localeCompare(a.below!))[0]
  return {name:f.name,code:f.code,asOf:s.asOf,last:r,avg:s.average,net:f.points[s.end],
    above:r?s.above(r.closing):null,count:s.hits.length,latest,days:latest&&r?r.session-latest.session:null,
    broken,again:broken?.state??(past.some(e=>e.state==='行情不全')?'行情不全':'未跌破')}
}))
const target=ref<number|''>('')
const cost=ref<number|''>('')
const units=ref<number|''>(0)
const cash=ref<number|''>('')
const watchPrice=ref<number|''>('')
const discount=ref<number|''>('')
const saved=ref(false)
watch(()=>props.fund.code,()=>{
  target.value=current.value
  units.value=props.fund.cost?'':0
  cost.value=props.fund.cost??''
  cash.value=''
  watchPrice.value=props.alert?.price??''
  discount.value=props.alert?.discount??''
  saved.value=false
},{immediate:true})
watch(()=>props.fund.cost,v=>{cost.value=v??''})
const plan=computed(()=>units.value===''?null:simulate(+target.value,+units.value,+cost.value,+cash.value))
function save(){
  emit('save',{price:+watchPrice.value||undefined,discount:+discount.value||undefined,rule:{...rule.value}})
  saved.value=true
}
function clear(){
  emit('save')
  watchPrice.value=discount.value=''
  saved.value=false
}
const span=computed(()=>sample.value.hits.length
  ? (range.value<0?sample.value.hits[0].day:sample.value.first)+' 至 '+sample.value.asOf
  : '暂无符合条件的样本')
</script>
<template>
<div class="analysis">
  <section class="filter">
    <div class="row">
      <b>大额申购</b>
      <select title="统计范围" v-model="range"><option v-for="n in ranges" :key="n" :value="n">{{rangeLabel(n)}}</option></select>
      <select title="筛选口径" v-model="rule.mode" @change="rule.value={amount:20,ratio:1,rank:90}[rule.mode]">
        <option v-for="(opt,key) in filters" :value="key">{{opt.name}}</option>
      </select>
      <select title="筛选门槛" v-model="rule.value">
        <option v-for="value in filters[rule.mode].values" :value="value">≥ {{value}}{{filters[rule.mode].unit}}</option>
      </select>
      <div class="space"/><small>{{span}}</small>
    </div>
    <small v-if="rule.mode==='rank'">当日正净申购在此前 60 个交易日正净申购中的排名，至少需 10 个历史样本。</small>
    <small v-if="rule.mode==='ratio'">新增份额 ÷ 前一交易日总份额。</small>
    <small v-if="range>0&&sample.coverage<range" class="gold">仅有 {{sample.coverage}} 个有效交易日，以下按可用样本计算。</small>
    <small v-if="range<0&&sample.hits.length< -range" class="gold">历史仅命中 {{sample.hits.length}} 次。</small>
  </section>
  <section class="metrics">
    <div><small>大额日加权均价 · {{sample.hits.length}} 次</small><b>{{price(sample.average)}}</b> <small>{{diff(current,sample.average)}}</small></div>
    <div><small>最近一次 · {{sample.latest?.day.slice(5)??'—'}}</small><b>{{price(sample.latest?.avg)}}</b> <small>{{diff(current,sample.latest?.avg)}}</small></div>
    <div><small>最大单日 · {{sample.biggest?.day.slice(5)??'—'}}</small><b>{{price(sample.biggest?.avg)}}</b> <small>{{diff(current,sample.biggest?.avg)}}</small></div>
    <div><small>参考成本高于现价的份额</small><b class="accent">{{percent(sample.above(current))}}</b></div>
  </section>
  <div class="split">
    <section>
      <h4><ChartBar/>大额日成本分布 <small>净申购额 / 亿</small></h4>
      <div class="bins">
        <div v-for="bin in bins" :key="bin.min" class="bin" :class="{inside:current>=bin.min&&current<bin.max}">
          <span>{{bin.min.toFixed(3)}} ~ {{bin.max.toFixed(3)}}</span>
          <div><div :style="{width:100*bin.total/max+'%'}"/></div>
          <b>{{bin.total.toFixed(2)}}</b>
        </div>
        <p v-if="!bins.length">暂无可用价格分布</p>
      </div>
      <div class="row trial">试算价
        <input type="number" aria-label="试算价" v-model="target" min="0.001" step="0.001">
        <button title="重置到最新收盘价" @click="target=current"><RotateCcw/></button>
        <div class="space"/><b>{{target&&target>0?diff(target,current):'—'}}</b>
      </div>
      <input class="slider" type="range" aria-label="调整试算价" step="0.001" :min="Math.max(0.001,Math.floor(current*700)/1000)" :max="Math.ceil(current*1200)/1000" v-model.number="target"/>
      <div class="row"><small>参考成本高于试算价的新增份额</small><div class="space"/><b class="accent">{{percent(sample.above(+target))}}</b></div>
    </section>
    <section>
      <h4><Calculator/>模拟加仓 <small>按 100 份整手 · 不计费用</small></h4>
      <div class="inputs">
        <label>当前份额<input type="number" v-model="units" min="0" step="1" placeholder="填写持有份额"></label>
        <label>原均价 / 元<input type="number" v-model="cost" min="0" step="0.0001" placeholder="未持有可留空"></label>
        <label>加仓预算 / 元<input type="number" v-model="cash" min="0.01" step="0.01" placeholder="输入金额"></label>
      </div>
      <div class="results">
        <div><small>预计买入 / 份</small><b>{{plan?.added.toLocaleString()??'—'}}</b></div>
        <div><small>实际使用 / 元</small><b>{{plan?.spend.toFixed(2)??'—'}}</b></div>
        <div><small>合计份额</small><b>{{plan?.shares.toLocaleString()??'—'}}</b></div>
        <div><small>新均价 / 元</small><b class="accent">{{price(plan?.average)}}</b></div>
        <div><small>回本所需涨幅</small><b>{{percent(plan?.recover)}}</b></div>
        <div><small>原均价变化</small><b>{{plan&&units?diff(plan.average,+cost):'—'}}</b></div>
      </div>
      <p v-if="cash!==''&&!plan" class="gold">预算最多两位小数，且应够买 100 份。请核对份额、持仓均价及试算价。</p>
      <small>按试算价再下跌，全部持仓新增损失 / 元</small>
      <div class="stress"><span v-for="n in [5,10,20]">跌 {{n}}% <b>{{plan?'-'+plan.loss(n/100).toFixed(2):'—'}}</b></span></div>
    </section>
  </div>
  <section>
    <nav><button v-for="n in ['入场追踪','后续风险','双创对比','价格提醒']" :class="{chosen:tab===n}" @click="tab=n"><Bell v-if="n==='价格提醒'"/>{{n}}</button></nav>
    <template v-if="tab==='入场追踪'">
      <div class="scroll"><table>
        <thead><tr><th>大额日</th><th>净申购 / 亿</th><th>均价</th><th>至今</th><th>期间最深跌幅</th><th>此后净申购 / 亿</th><th>首次跌破</th><th>跌破后再申购</th></tr></thead>
        <tbody><tr v-for="r in rows" :key="r.hit.day">
          <td>{{r.hit.day}}</td><td>{{amount(r.hit.flow)}}</td><td>{{price(r.hit.avg)}}</td>
          <td :class="current>=r.hit.avg?'up':'down'">{{diff(current,r.hit.avg)}}</td>
          <td>{{percent(r.worst)}}</td><td>{{amount(r.net)}}</td><td>{{r.below??'—'}}</td><td>{{r.state}}</td>
        </tr></tbody>
      </table></div>
      <p v-if="!rows.length">当前条件无大额申购记录。</p>
      <small>大额日次日起统计，跌破按收盘价低于该日均价，再申购须在跌破之后达标。资金累计至 {{sample.asOf??'—'}}。</small>
    </template>
    <template v-else-if="tab==='后续风险'">
      <div class="scroll"><table>
        <thead><tr><th>观察期</th><th>有效 / 全部</th><th>缺行情</th><th>上涨占比</th><th>收益中位数</th><th>跌超 5%</th><th>跌超 10%</th><th>最深跌幅</th></tr></thead>
        <tbody><tr v-for="r in history"><td>{{r.n}} 个交易日</td><td>{{r.count}} / {{sample.hits.length}}</td><td>{{r.incomplete}}</td>
          <td>{{percent(r.up)}}</td><td>{{percent(r.median)}}</td><td>{{percent(r.below(.05))}}</td><td>{{percent(r.below(.1))}}</td><td>{{percent(r.worst)}}</td>
        </tr></tbody>
      </table></div>
      <small>基准为大额日成交均价，收益取期末收盘，跌幅取次日起区间最低。事件可重叠，历史频率不代表未来概率。</small>
    </template>
    <template v-else-if="tab==='双创对比'">
      <table class="compare">
        <thead><tr><th>同一筛选条件</th><th v-for="p in pair">{{p.name}} · {{p.code}}</th></tr></thead>
        <tbody>
          <tr><td>最新收盘 / 行情日</td><td v-for="p in pair">{{p.last?.closing.toFixed(3)}} · {{p.last?.day}}</td></tr>
          <tr><td>净申购截止</td><td v-for="p in pair">{{p.asOf??'—'}}</td></tr>
          <tr><td>5 日 / 40 日净申购（亿）</td><td v-for="p in pair">{{amount(p.net?.short.net)}} / {{amount(p.net?.long.net)}}</td></tr>
          <tr><td>大额次数 / 加权均价</td><td v-for="p in pair">{{p.count}} / {{price(p.avg)}}</td></tr>
          <tr><td>现价偏离加权均价</td><td v-for="p in pair">{{p.last?diff(p.last.closing,p.avg):'—'}}</td></tr>
          <tr><td>参考成本高于现价的份额</td><td v-for="p in pair">{{percent(p.above)}}</td></tr>
          <tr><td>最近大额日 / 距今交易日</td><td v-for="p in pair">{{p.latest?.day??'—'}} / {{p.days??'—'}}</td></tr>
          <tr><td>最近跌破日 / 对应大额日</td><td v-for="p in pair">{{p.broken?.below??'—'}} / {{p.broken?.hit.day??'—'}}</td></tr>
          <tr><td>最近被跌破的事件 · 再申购</td><td v-for="p in pair">{{p.count?p.again:'—'}}</td></tr>
        </tbody>
      </table>
    </template>
    <form v-else @submit.prevent="save" @input="saved=false">
      <div class="row tools">
        <label>收盘价不高于 <input type="number" min="0.001" step="0.001" v-model="watchPrice" placeholder="元"></label>
        <label>或低于最近大额均价 <input type="number" min="0.1" max="99.9" step="0.1" v-model="discount" placeholder="%"> %</label>
        <button class="primary" :disabled="!watchPrice&&!discount"><Check/>{{saved?'已保存':'保存提醒'}}</button>
        <button v-if="alert" type="button" @click="clear"><BellOff/>清除</button>
      </div>
      <p>仅在当前浏览器内提醒，按最新收盘价判断。大额口径随保存时的筛选条件固定，不限统计天数。</p>
      <small v-if="alert?.discount">已保存：{{filters[alert.rule.mode].name}} ≥ {{alert.rule.value}}{{filters[alert.rule.mode].unit}}</small>
    </form>
  </section>
  <section><small>参考成本按大额日新增份额加权，非特定机构实际持仓。模拟加仓不修改持仓记录。</small></section>
</div>
</template>
