import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import type { AuthResult } from '../types/api'

const TOKEN_KEY = 'zhimian.token'
const USERNAME_KEY = 'zhimian.username'

export const useAuthStore = defineStore('auth', () => {
  const token = ref(localStorage.getItem(TOKEN_KEY) ?? '')
  const username = ref(localStorage.getItem(USERNAME_KEY) ?? '')
  const isAuthenticated = computed(() => token.value.length > 0)

  function setSession(result: AuthResult) {
    token.value = result.token
    username.value = result.username
    localStorage.setItem(TOKEN_KEY, result.token)
    localStorage.setItem(USERNAME_KEY, result.username)
  }

  function clearSession() {
    token.value = ''
    username.value = ''
    localStorage.removeItem(TOKEN_KEY)
    localStorage.removeItem(USERNAME_KEY)
  }

  return { token, username, isAuthenticated, setSession, clearSession }
})
