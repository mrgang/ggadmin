import { describe, expect, it } from 'vitest'
import { resolveRoutePath } from './path'

describe('resolveRoutePath', () => {
  it('拼接基础路径与相对路由', () => {
    expect(resolveRoutePath('/system', 'user')).toBe('/system/user')
    expect(resolveRoutePath('/system/', '/user//list')).toBe('/user/list')
    expect(resolveRoutePath('', 'system/user')).toBe('/system/user')
  })

  it('解析..与.片段', () => {
    expect(resolveRoutePath('/system/user', '../role')).toBe('/system/role')
    expect(resolveRoutePath('/a/b', './c')).toBe('/a/b/c')
    expect(resolveRoutePath('/a/b', '../../..')).toBe('/')
  })

  it('外链优先，空路由返回基础路径', () => {
    expect(resolveRoutePath('/system', 'https://example.com')).toBe('https://example.com')
    expect(resolveRoutePath('https://example.com', 'user')).toBe('https://example.com')
    expect(resolveRoutePath('/system/user')).toBe('/system/user')
    expect(resolveRoutePath('', '')).toBe('/')
  })
})
