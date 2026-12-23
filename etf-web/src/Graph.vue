<script setup lang="ts">
import {onMounted,onUnmounted,ref,watch} from 'vue'
import {init,use,type ECharts} from 'echarts/core'
import {BarChart,CandlestickChart,LineChart,ScatterChart} from 'echarts/charts'
import {GridComponent,TooltipComponent,AxisPointerComponent} from 'echarts/components'
import {CanvasRenderer} from 'echarts/renderers'
import type {Point} from './market'
use([BarChart,CandlestickChart,LineChart,ScatterChart,GridComponent,TooltipComponent,AxisPointerComponent,CanvasRenderer])
const props=defineProps<{rows:Point[],night:boolean,cost?:number}>()
const el=ref<HTMLElement>()
let chart:ECharts
const resize=new ResizeObserver(()=>chart?.resize())
function draw(){
  const a=props.rows
  const color=props.night?'#9ba8b1':'#687982'
  const line=props.night?'#26323a':'#e7ecef'
  const times=a.map(d=>d.day.slice(5))
  const paint=(val:number)=>val>=0?'#ed575d':'#16af8b'
  function price(name:string,data:(number|null)[],c:string) {
    return {type:'line',name,data,showSymbol:true,symbol:'circle',symbolSize:4,color:c,lineStyle:{width:1.6}}
  }
  chart.setOption({
    animation:false,grid:[{left:50,right:14,top:14,height:'65%'},{left:50,right:14,top:'73%',bottom:30}],
    axisPointer:{link:[{xAxisIndex:'all'}]},
    tooltip:{trigger:'axis',confine:true,renderMode:'richText',formatter:(items:any[])=>{
      const r=a[items[0].dataIndex]
      return [r.day,'开 '+r.opening+'   收 '+r.closing,'高 '+r.high+'   低 '+r.low,
        '净申购 '+(r.flow?.toFixed(2)??'待补')+' 亿','总份额 '+(r.shares?(r.shares/1e8).toFixed(2)+' 亿份':'待补'),
        ...(r.large?['大额日均价 '+r.avg.toFixed(4)+'　至今 '+((a.at(-1)!.closing/r.avg-1)*100).toFixed(2)+'%']:[]),
        '5 日参考 '+(r.short.price?.toFixed(4)??'—'),'40 日参考 '+(r.long.price?.toFixed(4)??'—')].join('\n')
    }},
    xAxis:[0,1].map(i=>({type:'category',gridIndex:i,data:times,axisTick:{show:false},axisLine:{show:false},axisLabel:{show:i===1,color}})),
    yAxis:[0,1].map(i=>({type:'value',gridIndex:i,scale:i===0,splitNumber:i===0?5:2,axisLabel:{color},splitLine:{lineStyle:{color:line}}})),
    series:[
      {type:'candlestick',name:'日线',itemStyle:{color:paint(1),borderColor:paint(1),color0:paint(-1),borderColor0:paint(-1)},
        data:a.map(d=>[d.opening,d.closing,d.low,d.high])},
      price('5日',a.map(r=>r.short.price),'#e89a25'),price('40日',a.map(r=>r.long.price),'#4587ed'),
      ...(props.cost?[price('持仓',a.map(()=>props.cost!),'#bd7be7')]:[]),
      {type:'scatter',name:'大额申购',z:5,itemStyle:{color:'#f2b745',borderColor:'#855829'},
        data:a.map((r,i)=>r.large?{value:[i,r.avg],symbolSize:Math.min(19,4+Math.sqrt(r.flow!))}:null)},
      {type:'bar',name:'净申购',xAxisIndex:1,yAxisIndex:1,data:a.map(d=>({value:d.flow,itemStyle:{color:paint(d.flow??0),opacity:d.large?1:.55}}))}
    ]
  },true)
}
onMounted(()=>{chart=init(el.value!);resize.observe(el.value!);draw()})
watch(()=>[props.rows,props.night,props.cost],draw)
onUnmounted(()=>{resize.disconnect(); chart.dispose()})
</script>
<template><div class="graph" ref="el"/></template>
