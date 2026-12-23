import type { OrgNode } from '@/api/types'

export interface OrgOption {
  id: string
  name: string
  /** 带缩进的全名，用于下拉展示 */
  label: string
  depth: number
}

/** 组织树扁平化为下拉选项（保持树顺序，用全角空格缩进表示层级） */
export function flattenOrgOptions(nodes: OrgNode[], depth = 0): OrgOption[] {
  const out: OrgOption[] = []
  nodes.forEach((n) => {
    out.push({ id: n.id, name: n.name, label: '　'.repeat(depth) + n.name, depth })
    if (n.children?.length) out.push(...flattenOrgOptions(n.children, depth + 1))
  })
  return out
}

/** el-tree-select 的字段映射 */
export const ORG_TREE_PROPS = { label: 'name', children: 'children', value: 'id' } as const

/** 资源所属组织的展示文案：空表示公共资源 */
export function orgDisplayName(orgName?: string | null): string {
  return orgName && orgName.trim() ? orgName : '公共'
}

/**
 * 管理员可管辖的组织集合：被直接分配的组织节点 + 其全部后代节点
 * （与后端 adminScopeOrgIds 的递归子树语义一致）。
 */
export function orgScopeSet(nodes: OrgNode[], assigned: string[]): Set<string> {
  const roots = new Set(assigned.filter(Boolean))
  const out = new Set<string>()
  const walk = (list: OrgNode[], inside: boolean) => {
    list.forEach((n) => {
      const hit = inside || roots.has(n.id)
      if (hit) out.add(n.id)
      if (n.children?.length) walk(n.children, hit)
    })
  }
  walk(nodes, false)
  return out
}
