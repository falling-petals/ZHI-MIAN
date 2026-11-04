<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { register } from '../api/auth'
import { errorMessage } from '../api/http'
import { useAuthStore } from '../stores/auth'

const router = useRouter()
const auth = useAuthStore()
const username = ref('')
const password = ref('')
const error = ref('')
const submitting = ref(false)

async function submit() {
  error.value = ''
  submitting.value = true
  try {
    auth.setSession(await register(username.value, password.value))
    await router.push('/resumes')
  } catch (caught) {
    error.value = errorMessage(caught)
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <main class="auth-shell"><section class="auth-intro"><p class="wordmark">智面 / ZHIMIAN</p><h1>从一份简历，建立完整求职闭环。</h1><p>把经验转译成岗位真正需要的能力信号。</p></section><form class="auth-form" @submit.prevent="submit"><p class="eyebrow">开始使用</p><h2>创建账号</h2><label>用户名<input v-model.trim="username" autocomplete="username" required minlength="3" maxlength="32"></label><label>密码<input v-model="password" type="password" autocomplete="new-password" required minlength="8" maxlength="72"></label><p v-if="error" class="form-error">{{ error }}</p><button :disabled="submitting">{{ submitting ? '正在创建' : '创建并进入' }}</button><RouterLink to="/login">返回登录</RouterLink></form></main>
</template>
