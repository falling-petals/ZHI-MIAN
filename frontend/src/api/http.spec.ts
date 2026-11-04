import { AxiosError } from 'axios'
import { describe, expect, it } from 'vitest'
import { errorMessage } from './http'

describe('errorMessage', () => {
  it('将客户端超时显示为明确提示', () => {
    expect(errorMessage(new AxiosError('timeout', 'ECONNABORTED')))
      .toBe('AI 生成超时，请稍后重试')
  })
})
