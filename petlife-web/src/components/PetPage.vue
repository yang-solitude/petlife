<script setup lang="ts">
import {ref,onMounted} from 'vue'
import {ElMessage,ElMessageBox} from 'element-plus'
import {business} from '../lib/business-api'
import {ApiError} from '../lib/api'
import type {Pet} from '../lib/types'
const emit=defineEmits<{changed:[];unauthorized:[]}>()
const pets=ref<Pet[]>([]),draft=ref<Partial<Pet>|null>(null),busy=ref(false),error=ref('')
const fresh=()=>({nickname:'',species:'DOG' as const,sex:'UNKNOWN',breed:'',weightKg:5,notes:''})
function fail(e:unknown){error.value=e instanceof Error?e.message:'操作失败';if(e instanceof ApiError&&e.status===401)emit('unauthorized')}
async function load(){try{pets.value=await business.pets()}catch(e){fail(e)}}
async function save(){if(!draft.value)return;busy.value=true;try{const d=draft.value;await business.savePet(d.id||null,{nickname:d.nickname,species:d.species,sex:d.sex,breed:d.breed,birthDate:d.birthDate||null,weightKg:Number(d.weightKg),notes:d.notes,avatarAssetId:d.avatarAssetId||null});draft.value=null;await load();emit('changed');ElMessage.success('宠物档案已保存')}catch(e){fail(e)}finally{busy.value=false}}
async function remove(p:Pet){try{await ElMessageBox.confirm(`删除${p.nickname}的档案？历史订单会保留；进行中的预约需要先处理。`,'删除宠物');await business.deletePet(p.id);await load();emit('changed')}catch(e){if(e!=='cancel'&&e!=='close')fail(e)}}
onMounted(load)
</script>
<template><section class="workspace-view"><div class="workspace-head"><h1>先认识它，再照顾它。</h1><p>种类与体重决定适用服务；已有订单保留下单时的宠物资料。</p><button class="primary-button" @click="draft=fresh()">添加宠物</button></div><p v-if="error" class="inline-error">{{error}}</p><div class="pet-cards"><article v-for="p in pets" :key="p.id" class="pet-card"><div class="pet-card-avatar">{{p.species==='CAT'?'🐈':'🐕'}}</div><div><h3>{{p.nickname}}</h3><p>{{p.breed||p.species}} · {{p.weightKg}} kg</p><p>{{p.notes}}</p><button class="quiet-button" @click="draft={...p}">编辑</button> <button class="quiet-button" @click="remove(p)">删除</button></div></article><p v-if="!pets.length" class="empty-state">添加宠物档案后即可预约适合它的服务。</p></div><el-dialog :model-value="!!draft" title="宠物档案" width="min(560px,94vw)" @close="draft=null"><form v-if="draft" class="editor-panel" @submit.prevent="save"><label>昵称<input v-model="draft.nickname" required maxlength="40" /></label><label>种类<select v-model="draft.species"><option value="DOG">狗狗</option><option value="CAT">猫咪</option></select></label><label>品种<input v-model="draft.breed" maxlength="80" /></label><label>性别<select v-model="draft.sex"><option value="UNKNOWN">未知</option><option value="MALE">公</option><option value="FEMALE">母</option></select></label><label>体重（kg）<input v-model="draft.weightKg" type="number" min="0.01" max="9999.99" step="0.01" required /></label><label>护理备注<textarea v-model="draft.notes" maxlength="500" /></label><p v-if="error" class="inline-error">{{error}}</p><button class="primary-button" :disabled="busy">保存档案</button></form></el-dialog></section></template>
