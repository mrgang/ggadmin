// @vitest-environment jsdom
import { describe, expect, it } from 'vitest'
import { sanitizeRichHtml, sanitizeFooterHtml, hasRichTextContent } from './sanitizeHtml'

describe('富文本清洗', () => {
  it('移除脚本与危险属性，保留白名单标签', () => {
    const cleaned = sanitizeRichHtml('<p onclick="alert(1)">你好<script>alert(2)</script></p>')
    expect(cleaned).toBe('<p>你好</p>')
    expect(cleaned).not.toContain('script')
    expect(cleaned).not.toContain('onclick')
  })

  it('只保留安全链接与图片来源', () => {
    expect(sanitizeRichHtml('<a href="javascript:alert(1)">危险</a>')).not.toContain('javascript:')
    expect(sanitizeRichHtml('<a href="https://example.com">安全</a>'))
      .toBe('<a href="https://example.com" target="_blank" rel="noopener noreferrer">安全</a>')
    expect(sanitizeRichHtml('<img src="/logo.png" alt="logo">')).toBe('<img src="/logo.png" alt="logo">')
    expect(sanitizeRichHtml('<img src="javascript:alert(1)">')).toBe('')
  })

  it('危险样式整段丢弃，安全样式保留', () => {
    const unsafe = sanitizeRichHtml('<span style="color: red; background: url(javascript:alert(1)); font-size: 14px">x</span>')
    expect(unsafe).toBe('<span>x</span>')
    const safe = sanitizeRichHtml('<span style="color: red; font-size: 14px">x</span>')
    expect(safe).toBe('<span style="color: red; font-size: 14px">x</span>')
  })

  it('页脚只保留有限的文字与链接标签', () => {
    expect(sanitizeFooterHtml('<div><strong>版权</strong><script>x</script></div>')).toBe('<strong>版权</strong>')
    expect(sanitizeFooterHtml('<p style="color:red">段落</p>')).toBe('段落')
  })

  it('纯文本换行转 br，并正确判断有效内容', () => {
    expect(sanitizeRichHtml('第一行\n第二行')).toBe('第一行<br>第二行')
    expect(hasRichTextContent('')).toBe(false)
    expect(hasRichTextContent('<p>   </p>')).toBe(false)
    expect(hasRichTextContent('<script>alert(1)</script>')).toBe(false)
    expect(hasRichTextContent('<img src="/a.png">')).toBe(true)
    expect(hasRichTextContent('<p>公告</p>')).toBe(true)
  })
})
