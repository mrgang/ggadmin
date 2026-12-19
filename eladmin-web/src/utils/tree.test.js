import { describe, expect, it } from 'vitest'
import {
  normalizeDeptNodes,
  flattenTreeNodes,
  collectExpandedKeys,
  collectDescendantIds
} from './tree'

const nodes = [
  { id: 1, name: '总部', children: [{ id: 2, name: '研发部' }] },
  { id: 3, name: '分公司', hasChildren: true }
]

describe('树形工具', () => {
  it('规范化节点标签、isLeaf 与空 children', () => {
    const normalized = normalizeDeptNodes(nodes)
    expect(normalized[0].label).toBe('总部')
    expect(normalized[0].isLeaf).toBe(false)
    expect(normalized[0].children[0].label).toBe('研发部')
    expect(normalized[0].children[0].isLeaf).toBe(true)
    expect('children' in normalized[0].children[0]).toBe(false)
    expect(normalized[1].isLeaf).toBe(false)
    expect(normalizeDeptNodes(null)).toEqual([])
  })

  it('不修改原始节点', () => {
    normalizeDeptNodes(nodes)
    expect(nodes[0].label).toBeUndefined()
  })

  it('拍平节点并收集需展开的父节点', () => {
    expect(flattenTreeNodes(nodes)).toEqual([
      { id: 1, label: '总部' },
      { id: 2, label: '研发部' },
      { id: 3, label: '分公司' }
    ])
    expect(collectExpandedKeys(nodes)).toEqual([1])
    expect(flattenTreeNodes(null)).toEqual([])
    expect(collectExpandedKeys(null)).toEqual([])
  })

  it('收集 el-tree 子节点 ID', () => {
    const treeNode = {
      data: { id: 0 },
      childNodes: [
        { data: { id: 1 }, childNodes: [{ data: { id: 11 }, childNodes: [] }] },
        { data: { id: 2 }, childNodes: [] }
      ]
    }
    expect(collectDescendantIds(treeNode)).toEqual([1, 11, 2])
    expect(collectDescendantIds(null)).toEqual([])
  })
})
