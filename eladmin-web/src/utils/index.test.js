import { describe, expect, it, vi } from 'vitest'
import {
  parseTime,
  byteLength,
  cleanArray,
  param,
  param2Obj,
  objectMerge,
  deepClone,
  uniqueArr,
  regEmail,
  regMobile,
  isStorageFilePreviewable,
  debounce
} from './index'

describe('时间与字符串工具', () => {
  it('parseTime 按模板格式化并补零', () => {
    const date = new Date(2024, 0, 2, 3, 4, 5)
    expect(parseTime(date)).toBe('2024-01-02 03:04:05')
    expect(parseTime(date, '{y}/{m}/{d}')).toBe('2024/01/02')
    expect(parseTime(null)).toBe('')
    expect(parseTime()).toBeNull()
  })

  it('byteLength 按 UTF-8 计算', () => {
    expect(byteLength('')).toBe(0)
    expect(byteLength('abc')).toBe(3)
    expect(byteLength('中文a')).toBe(7)
  })

  it('脱敏邮箱与手机号', () => {
    expect(regEmail('alice@example.com')).toBe('ali**@example.com')
    expect(regEmail('ab@example.com')).toBe('ab@example.com')
    expect(regEmail(null)).toBe('')
    expect(regMobile('13800138000')).toBe('138****8000')
    expect(regMobile('1234567')).toBe('1234567')
  })
})

describe('参数与对象工具', () => {
  it('cleanArray 过滤假值，param 序列化并忽略 undefined', () => {
    expect(cleanArray([0, 1, null, '', 2])).toEqual([1, 2])
    expect(cleanArray(null)).toEqual([])
    expect(param({ a: 1, b: undefined, c: '中文' })).toBe('a=1&c=%E4%B8%AD%E6%96%87')
    expect(param(null)).toBe('')
  })

  it('param2Obj 解析查询参数且防护原型污染', () => {
    expect(param2Obj('/user?name=alice&age=18')).toEqual({ name: 'alice', age: '18' })
    expect(param2Obj('/user?a=1&a=2')).toEqual({ a: '2' })
    expect(param2Obj('/user')).toEqual({})
    expect(param2Obj('/user?__proto__=polluted&safe=1')).toEqual({ safe: '1' })
    expect({}.polluted).toBeUndefined()
  })

  it('objectMerge 递归合并并忽略危险键', () => {
    const target = { a: 1, nested: { x: 1 } }
    const merged = objectMerge(target, { b: 2, nested: { y: 2 }, __proto__: { polluted: true } })
    expect(merged).toEqual({ a: 1, b: 2, nested: { x: 1, y: 2 } })
    expect({}.polluted).toBeUndefined()
    expect(objectMerge({}, [1, 2])).toEqual([1, 2])
  })

  it('deepClone 复制嵌套对象与循环引用', () => {
    const source = { date: new Date(2024, 0, 1), list: [1, { x: 2 }] }
    source.self = source
    const clone = deepClone(source)
    expect(clone).not.toBe(source)
    expect(clone.list[1]).not.toBe(source.list[1])
    expect(clone.self).toBe(clone)
    expect(clone.date).not.toBe(source.date)
    expect(clone.date.getTime()).toBe(source.date.getTime())
  })

  it('uniqueArr 去重', () => {
    expect(uniqueArr([1, 2, 2, 3])).toEqual([1, 2, 3])
    expect(uniqueArr(null)).toEqual([])
  })
})

describe('文件预览与防抖', () => {
  it('仅允许安全后缀内联预览', () => {
    expect(isStorageFilePreviewable({ suffix: 'PNG' })).toBe(true)
    expect(isStorageFilePreviewable({ name: 'report.pdf' })).toBe(true)
    expect(isStorageFilePreviewable({ suffix: 'html' })).toBe(false)
    expect(isStorageFilePreviewable({ name: 'evil.svg' })).toBe(false)
    expect(isStorageFilePreviewable(null)).toBe(false)
  })

  it('debounce 在等待结束后只调用一次', () => {
    vi.useFakeTimers()
    const fn = vi.fn()
    const debounced = debounce(fn, 100)
    debounced('a')
    debounced('b')
    expect(fn).not.toHaveBeenCalled()
    vi.advanceTimersByTime(100)
    expect(fn).toHaveBeenCalledTimes(1)
    expect(fn).toHaveBeenCalledWith('b')
    vi.useRealTimers()
  })
})
