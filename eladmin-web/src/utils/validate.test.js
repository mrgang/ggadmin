import { describe, expect, it, vi } from 'vitest'
import {
  isExternal,
  validURL,
  validLowerCase,
  validUpperCase,
  validAlphabets,
  validEmail,
  isvalidPhone,
  isString,
  isArray,
  validateIP,
  validatePhoneTwo,
  validateTelephone,
  validatePhone,
  validateIdNo
} from './validate'

describe('链接与字符串校验', () => {
  it('识别外链与合法 URL', () => {
    expect(isExternal('https://example.com/a')).toBe(true)
    expect(isExternal('mailto:a@example.com')).toBe(true)
    expect(isExternal('/system/user')).toBe(false)
    expect(validURL('https://example.com/path')).toBe(true)
    expect(validURL('ftp://files.example.com')).toBe(true)
    expect(validURL('not-a-url')).toBe(false)
  })

  it('校验字母大小写、邮箱与手机号', () => {
    expect(validLowerCase('abc')).toBe(true)
    expect(validLowerCase('aBc')).toBe(false)
    expect(validUpperCase('ABC')).toBe(true)
    expect(validAlphabets('AbC')).toBe(true)
    expect(validAlphabets('abc1')).toBe(false)
    expect(validEmail('alice@example.com')).toBe(true)
    expect(validEmail('alice-at-example.com')).toBe(false)
    expect(isvalidPhone('13800138000')).toBe(true)
    expect(isvalidPhone('12345678901')).toBe(false)
  })

  it('判断字符串与数组类型', () => {
    expect(isString('x')).toBe(true)
    expect(isString(new String('x'))).toBe(true)
    expect(isString(1)).toBe(false)
    expect(isArray([])).toBe(true)
    expect(isArray({})).toBe(false)
  })
})

describe('表单校验器', () => {
  it('空值一律放行', () => {
    const callback = vi.fn()
    validateIP(null, '', callback)
    validatePhoneTwo(null, undefined, callback)
    validateTelephone(null, null, callback)
    validatePhone(null, '', callback)
    validateIdNo(null, '', callback)
    expect(callback).toHaveBeenCalledTimes(5)
    expect(callback.mock.calls.every(args => args.length === 0)).toBe(true)
  })

  it('IP 校验只接受合法 IPv4', () => {
    const ok = vi.fn()
    const bad = vi.fn()
    validateIP(null, '192.168.1.1', ok)
    validateIP(null, '256.1.1.1', bad)
    expect(ok).toHaveBeenCalledWith()
    expect(bad.mock.calls[0][0]).toBeInstanceOf(Error)
  })

  it('手机号、固话与身份证校验', () => {
    const callback = vi.fn()
    validatePhone(null, '13800138000', callback)
    validatePhone(null, '12345', callback)
    expect(callback.mock.calls[0]).toEqual([])
    expect(callback.mock.calls[1][0]).toBeInstanceOf(Error)

    const telephone = vi.fn()
    validateTelephone(null, '010-12345678', telephone)
    validateTelephone(null, '13800138000', telephone)
    expect(telephone.mock.calls[0]).toEqual([])
    expect(telephone.mock.calls[1][0]).toBeInstanceOf(Error)

    const both = vi.fn()
    validatePhoneTwo(null, '010-12345678', both)
    validatePhoneTwo(null, 'abc', both)
    expect(both.mock.calls[0]).toEqual([])
    expect(both.mock.calls[1][0]).toBeInstanceOf(Error)

    const idNo = vi.fn()
    validateIdNo(null, '11010119900101123X', idNo)
    validateIdNo(null, '123', idNo)
    expect(idNo.mock.calls[0]).toEqual([])
    expect(idNo.mock.calls[1][0]).toBeInstanceOf(Error)
  })
})
