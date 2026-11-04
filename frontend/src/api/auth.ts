import { http, unwrap } from './http'
import type { AuthResult } from '../types/api'

export function login(username: string, password: string) {
  return unwrap<AuthResult>(http.post('/auth/login', { username, password }))
}

export function register(username: string, password: string) {
  return unwrap<AuthResult>(http.post('/auth/register', { username, password }))
}
