<script setup lang="ts">
import { ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { login } from '../api/auth'
import { errorMessage } from '../api/http'
import { useAuthStore } from '../stores/auth'

const router = useRouter()
const route = useRoute()
const auth = useAuthStore()
const username = ref('')
const password = ref('')
const error = ref('')
const submitting = ref(false)

async function submit() {
  error.value = ''
  submitting.value = true
  try {
    auth.setSession(await login(username.value, password.value))
    await router.push(typeof route.query.redirect === 'string' ? route.query.redirect : '/resumes')
  } catch (caught) {
    error.value = errorMessage(caught)
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <main class="auth-shell"><section class="auth-intro"><p class="wordmark">智面 / ZHIMIAN</p><h1>让每一次求职准备都有据可循。</h1><p>岗位洞察、简历迭代与面试训练，在同一条工作线上推进。</p></section><form class="auth-form" @submit.prevent="submit"><p class="eyebrow">欢迎回来</p><h2>登录工作台</h2><label>用户名<input v-model.trim="username" autocomplete="username" required minlength="3" maxlength="32"></label><label>密码<input v-model="password" type="password" autocomplete="current-password" required minlength="8" maxlength="72"></label><p v-if="error" class="form-error">{{ error }}</p><button :disabled="submitting">{{ submitting ? '正在登录' : '登录' }}</button><RouterLink to="/register">创建账号</RouterLink></form></main>
</template>
