import axios from 'axios'
import type { ApiResponse } from '../types/api'

export const http = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL ?? '/api',
  timeout: 20_000,
})

http.interceptors.request.use((config) => {
  const token = localStorage.getItem('zhimian.token')
  if (token) config.headers.set('Authorization', `Bearer ${token}`)
  return config
})

http.interceptors.response.use(
  (response) => response,
  (error) => {
    if (error.response?.status === 401) {
      localStorage.removeItem('zhimian.token')
      localStorage.removeItem('zhimian.username')
      if (window.location.pathname !== '/login') window.location.assign('/login')
    }
    return Promise.reject(error)
  },
)

export async function unwrap<T>(request: Promise<{ data: ApiResponse<T> }>): Promise<T> {
  const response = await request
  if (response.data.code !== 'SUCCESS') throw new Error(response.data.message)
  return response.data.data
}

export function errorMessage(error: unknown): string {
  if (axios.isAxiosError<ApiResponse<never>>(error)) {
    if (error.code === 'ECONNABORTED') return 'AI 生成超时，请稍后重试'
    return error.response?.data.message ?? '请求失败，请稍后重试'
  }
  return error instanceof Error ? error.message : '请求失败，请稍后重试'
}
