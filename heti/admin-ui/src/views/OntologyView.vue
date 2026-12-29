<template>
  <div class="page page-fill ontology-page" :class="{ maximized }">
    <div class="page-header">
      <div>
        <h1 class="page-title">业务模型本体</h1>
      </div>
      <div class="header-actions">
        <el-button size="small" :icon="Tickets" @click="openActionDrawer">
          Action 审批<template v-if="pendingActionCount > 0">（{{ pendingActionCount }}）</template>
        </el-button>
        <el-tooltip :content="maximized ? '恢复' : '最大化'" placement="bottom">
          <el-button size="small" circle :icon="maximized ? ScaleToOriginal : FullScreen" @click="toggleMaximized" />
        </el-tooltip>
      </div>
    </div>

    <el-tabs v-model="activeTab" class="ontology-tabs" @tab-change="onTabChange">
      <el-tab-pane label="业务模型本体" name="ontology">
        <div class="ontology-workspace">
          <!-- 左侧：业务模型本体卡片列表 -->
          <aside v-show="!listCollapsed" class="ontology-list-panel page-card">
            <div class="panel-head">
              <div>
                <div class="panel-title">业务模型本体</div>
              </div>
              <div class="panel-head-actions">
                <el-button size="small" type="primary" :icon="Plus" @click="openCreateOntology">新建</el-button>
                <el-tooltip content="收起列表" placement="bottom">
                  <el-button size="small" text :icon="ArrowLeft" aria-label="收起业务模型本体列表" @click="listCollapsed = true" />
                </el-tooltip>
              </div>
            </div>
            <div class="list-search">
              <el-input
                v-model="keyword"
                size="small"
                placeholder="搜索名称 / 语义描述"
                clearable
                :prefix-icon="Search"
                @clear="handleSearch"
                @keyup.enter="handleSearch"
              />
            </div>
            <div v-loading="listLoading" class="ontology-card-list">
              <div
                v-for="row in summaries"
                :key="row.id"
                class="ontology-card"
                :class="{ active: current?.id === row.id }"
                @click="selectOntology(row)"
              >
                <div class="ontology-card-head">
                  <span class="ontology-card-name">{{ row.name }}</span>
                  <el-tag size="small" :type="row.enabled === false ? 'info' : 'success'" effect="light">
                    {{ row.enabled === false ? '停用' : '启用' }}
                  </el-tag>
                </div>
                <div class="ontology-card-desc">{{ row.semanticDescription || row.description || '暂无语义描述' }}</div>
                <div class="ontology-card-meta">
                  <span>{{ row.orgName || '公共资源' }}</span>
                  <span>对象 {{ row.nodeCount ?? 0 }} · 关系 {{ row.edgeCount ?? 0 }}</span>
                </div>
                <div class="ontology-card-meta">
                  <span :class="['gov-mini', (row.blockerCount || 0) > 0 ? 'bad' : 'ok']">治理 {{ row.governanceScore ?? 0 }} 分</span>
                  <span>{{ row.status === 'published' ? '已发布 ' + (row.version || '') : '草稿' }}</span>
                </div>
                <div class="ontology-card-actions" @click.stop>
                  <el-button link type="primary" size="small" @click="openEditOntology(row)">编辑</el-button>
                  <el-button link type="danger" size="small" @click="removeOntology(row)">删除</el-button>
                </div>
              </div>
              <el-empty v-if="!listLoading && summaries.length === 0" description="暂无业务模型本体" :image-size="56" />
            </div>
            <div class="list-pagination">
              <el-pagination
                v-model:current-page="listPage"
                :page-size="listSize"
                :total="listTotal"
                layout="prev, pager, next"
                small
                background
                @current-change="loadSummaries"
              />
            </div>
          </aside>
          <aside v-if="listCollapsed" class="ontology-list-rail page-card">
            <el-tooltip content="展开业务模型本体列表" placement="right">
              <el-button size="small" text :icon="ArrowRight" aria-label="展开业务模型本体列表" @click="listCollapsed = false" />
            </el-tooltip>
            <span class="rail-title">业务模型本体</span>
          </aside>

          <!-- 中间：可视化编辑画布 -->
          <section class="ontology-canvas-panel page-card" v-loading="detailLoading">
            <div class="canvas-toolbar">
              <div class="canvas-title">
                <span>{{ current?.name || '未选择业务模型本体' }}</span>
                <el-tag v-if="current?.semanticDescription" size="small" effect="plain" type="success" class="semantic-tag" :title="current.semanticDescription">
                  已配置语义
                </el-tag>
              </div>
              <div class="canvas-tools">
                <el-button
                  size="small"
                  plain
                  :type="(current?.governance?.blockerCount || 0) > 0 ? 'warning' : 'success'"
                  :disabled="!current"
                  @click="openGovernanceDrawer"
                >
                  治理 {{ current?.governance?.score ?? 0 }}/100 · 待办 {{ current?.governance?.todos?.length ?? 0 }}
                </el-button>
                <el-button
                  size="small"
                  class="resource-drawer-trigger"
                  :icon="FolderOpened"
                  :disabled="!current"
                  @click="resourceDrawerVisible = true"
                >
                  资源中心（{{ resourceTotal }}）
                </el-button>
                <div class="zoom-tools">
                  <el-button size="small" @click="zoomOut">−</el-button>
                  <span class="zoom-value">{{ Math.round(zoom * 100) }}%</span>
                  <el-button size="small" @click="zoomIn">+</el-button>
                  <el-button size="small" @click="resetView">重置</el-button>
                </div>
                <el-button size="small" :loading="saving" :disabled="!current" @click="saveGraph">保存</el-button>
                <el-button size="small" type="primary" :loading="publishing" :disabled="!current" @click="publishCurrent">发布</el-button>
              </div>
            </div>
            <div class="canvas-hint">
              <div class="canvas-add-actions">
                <el-button link type="primary" size="small" :disabled="!current" @click="addStructuredNode('entity')">＋ 业务实体</el-button>
                <el-button link type="primary" size="small" :disabled="!current" @click="addStructuredNode('action')">＋ API Action</el-button>
                <el-button link type="primary" size="small" :disabled="!current" @click="addStructuredNode('metric')">＋ 指标口径</el-button>
                <span class="canvas-edge-tip">点击连线选中，拖动曲线调整弧度；拖动端点切换锚点；双击编辑属性</span>
              </div>
            </div>
            <div
              ref="canvasEl"
              class="ontology-canvas"
              :class="{ connecting: !!connectDrag }"
              @dragover.prevent
              @drop="onCanvasDrop"
              @wheel.prevent="onCanvasWheel"
              @mousedown="onCanvasMouseDown"
              @click="onCanvasClick"
            >
              <div v-if="!current" class="canvas-empty">
                <el-empty description="请在左侧选择或新建业务模型本体" :image-size="80" />
              </div>
              <div v-else-if="!graph.nodes.length" class="canvas-guide">
                <div class="canvas-guide-title">落地治理 7 步引导</div>
                <div class="canvas-guide-desc">按顺序完成建模与治理配置，发布门禁通过后客户端 AI 才能按本体理解并受控调用。</div>
                <ol class="canvas-guide-steps">
                  <li v-for="(step, si) in guideSteps" :key="step.key" :class="{ done: step.done }">
                    <span class="step-index">{{ si + 1 }}</span>
                    <span class="step-text">{{ step.label }}<em v-if="step.hint"> · {{ step.hint }}</em></span>
                  </li>
                </ol>
              </div>
              <div
                v-else
                class="canvas-stage"
                :style="{ transform: `translate(${pan.x}px, ${pan.y}px) scale(${zoom})` }"
              >
                <svg class="edge-layer" width="4000" height="3000">
                  <defs>
                    <marker id="onto-arrow-business" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse">
                      <path d="M 0 0 L 10 5 L 0 10 z" fill="#3b6fb6" />
                    </marker>
                    <marker id="onto-arrow-binding" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse">
                      <path d="M 0 0 L 10 5 L 0 10 z" fill="#07C160" />
                    </marker>
                    <marker id="onto-arrow-rule" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse">
                      <path d="M 0 0 L 10 5 L 0 10 z" fill="#e08a00" />
                    </marker>
                    <marker id="onto-arrow-other" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse">
                      <path d="M 0 0 L 10 5 L 0 10 z" fill="#8e8e93" />
                    </marker>
                  </defs>
                  <path
                    v-if="connectDrag"
                    :d="connectDragPath"
                    class="edge-line edge-temp"
                    stroke-dasharray="6 4"
                  />
                  <path
                    v-if="edgeAnchorPreviewPath"
                    :d="edgeAnchorPreviewPath"
                    class="edge-line edge-temp"
                    stroke-dasharray="5 4"
                  />
                  <g
                    v-for="item in renderedEdges"
                    :key="item.edge.id"
                    class="edge-group"
                    :class="['rel-' + item.relationKey, { active: selectedEdgeId === item.edge.id, 'has-issue': !!edgeIssues[item.edge.id] }]"
                    @mousedown.stop
                    @click.stop="onEdgeClick(item.edge)"
                    @dblclick.stop="openEdgeEditor(item.edge)"
                  >
                    <path :d="item.path" class="edge-hit" @mousedown.stop="startEdgeDrag($event, item.edge)" />
                    <path :d="item.path" class="edge-line" :marker-end="item.markerUrl" />
                    <rect
                      :x="item.labelX - Math.max(28, (item.label.length + item.edge.cardinality.length) * 5)"
                      :y="item.labelY - 12"
                      :width="Math.max(56, (item.label.length + item.edge.cardinality.length) * 10)"
                      height="22"
                      rx="6"
                      class="edge-label-bg"
                    />
                    <text :x="item.labelX" :y="item.labelY + 4" text-anchor="middle" class="edge-label">
                      {{ item.edge.cardinality }}{{ item.label ? ' · ' + item.label : '' }}
                    </text>
                  </g>
                </svg>

                <div
                  v-for="node in graph.nodes"
                  :key="node.id"
                  class="ontology-node"
                  :class="['node-kind-' + (node.kind || 'custom'), { active: selectedNodeId === node.id, 'has-issue': !!nodeIssues[node.id], 'kind-entity-node': node.kind === 'entity', 'kind-action-node': node.kind === 'action', 'kind-metric-node': node.kind === 'metric' }]"
                  :style="{ left: node.x + 'px', top: node.y + 'px' }"
                  @mousedown.stop="startNodeDrag($event, node)"
                  @click.stop="onNodeClick(node)"
                  @dblclick.stop="openNodeEditor(node)"
                >
                  <div class="node-head">
                    <span class="node-kind" :class="'kind-' + (node.kind || 'custom')">{{ kindLabel(node.kind) }}</span>
                    <span class="node-name" :title="node.name">{{ node.name }}</span>
                    <span v-if="nodeIssues[node.id]" class="node-issue-badge" :title="nodeIssues[node.id]">!</span>
                  </div>
                  <div v-if="node.note" class="node-note">{{ node.note }}</div>
                  <div class="node-fields">
                    <div v-for="f in (node.fields || []).slice(0, 4)" :key="f.id" class="node-field">
                      <span class="node-field-name">{{ f.name }}</span>
                      <span class="node-field-type">{{ f.type || 'string' }}</span>
                    </div>
                    <div v-if="(node.fields || []).length > 4" class="node-field-more">+{{ (node.fields || []).length - 4 }} 个字段</div>
                    <div v-if="!(node.fields || []).length" class="node-field-more">暂无字段</div>
                  </div>
                  <div class="node-actions">
                    <button v-if="canPreviewNode(node)" type="button" @click.stop="openNodePreview(node)">预览</button>
                    <button v-if="canTestApiNode(node)" type="button" @click.stop="openNodeApiTest(node)">测试</button>
                    <button type="button" @click.stop="openNodeEditor(node)">属性</button>
                    <button type="button" class="danger" @click.stop="removeNode(node)">删除</button>
                  </div>
                  <span
                    v-for="anchor in ANCHORS"
                    :key="anchor.id"
                    class="node-anchor"
                    :class="'anchor-' + anchor.id"
                    :style="{ left: anchor.x + 'px', top: anchor.y + 'px' }"
                    :data-node-id="node.id"
                    :data-anchor-id="anchor.id"
                    @mousedown.stop.prevent="startAnchorDrag($event, node, anchor.id)"
                  ></span>
                </div>
                <template v-if="selectedEdgeHandles.length">
                  <div
                    v-for="h in selectedEdgeHandles"
                    :key="h.edge.id + '-' + h.side"
                    class="edge-endpoint-handle"
                    :class="['rel-' + h.relationKey, { dragging: edgeAnchorDrag && edgeAnchorDrag.edgeId === h.edge.id && edgeAnchorDrag.side === h.side }]"
                    :style="{ left: h.x + 'px', top: h.y + 'px' }"
                    :title="h.side === 'from' ? '拖动调整起点锚点' : '拖动调整终点锚点'"
                    @mousedown.stop.prevent="startEdgeAnchorDrag($event, h.edge, h.side)"
                  ></div>
                </template>
              </div>
            </div>
          </section>

        </div>

        <!-- 右侧资源中心抽屉：仅业务模型本体使用，三张资源选项卡切换 -->
        <transition name="resource-drawer">
          <div v-if="resourceDrawerVisible" class="resource-drawer-panel">
            <div class="resource-drawer-body">
              <div class="panel-head">
                <div>
                  <div class="panel-title">资源中心</div>
                  <div class="panel-sub">仅展示当前账号组织范围内有权限的资源，拖入左侧画布使用</div>
                </div>
                <div class="drawer-head-actions">
                  <el-tooltip content="刷新" placement="bottom">
                    <el-button circle size="small" :icon="Refresh" :loading="resourcesLoading" @click="loadResources" />
                  </el-tooltip>
                  <el-tooltip content="关闭" placement="bottom">
                    <el-button circle size="small" :icon="Close" @click="resourceDrawerVisible = false" />
                  </el-tooltip>
                </div>
              </div>

              <div class="resource-search">
                <el-input
                  v-model="resourceKeyword"
                  size="small"
                  clearable
                  placeholder="搜索资源（支持中英文关键词）"
                  :prefix-icon="Search"
                />
              </div>

              <div class="resource-tab-cards">
                <button
                  type="button"
                  class="resource-tab-card"
                  :class="{ active: resourceTab === 'databases' }"
                  title="数据库资源"
                  aria-label="数据库资源"
                  @click="resourceTab = 'databases'"
                >
                  <el-icon class="rt-icon"><Coin /></el-icon>
                  <span class="rt-count">{{ filteredDatabases.length }}</span>
                </button>
                <button
                  type="button"
                  class="resource-tab-card"
                  :class="{ active: resourceTab === 'apis' }"
                  title="API 接口资源"
                  aria-label="API 接口资源"
                  @click="resourceTab = 'apis'"
                >
                  <el-icon class="rt-icon"><Connection /></el-icon>
                  <span class="rt-count">{{ filteredApis.length }}</span>
                </button>
                <button
                  type="button"
                  class="resource-tab-card"
                  :class="{ active: resourceTab === 'documents' }"
                  title="文档库资源"
                  aria-label="文档库资源"
                  @click="resourceTab = 'documents'"
                >
                  <el-icon class="rt-icon"><FolderOpened /></el-icon>
                  <span class="rt-count">{{ filteredDocuments.length }}</span>
                </button>
              </div>

              <div class="resource-drawer-list">
                <template v-if="resourceTab === 'databases'">
                  <div class="resource-list-head">
                    <el-button size="small" type="primary" :icon="Plus" @click="openCustomSqlDialog()">新增自定义查询视图</el-button>
                    <span class="resource-list-tip">自定义查询视图仅支持只读 SQL，字段自动按已保存密码识别</span>
                  </div>
                  <div v-if="!filteredDatabases.length" class="resource-empty">{{ resourceKeyword.trim() ? '未找到匹配的数据库资源' : '暂无可用的数据库资源，请先在「数据库集成资源」中保存连接密码或配置语义目录' }}</div>
                  <div v-for="group in dbGroups" :key="group.name" class="resource-group">
                    <div class="resource-group-name">{{ group.name }}<span v-if="group.orgName"> · {{ group.orgName }}</span></div>
                    <div
                      v-for="res in group.items"
                      :key="res.id"
                      class="resource-item"
                      draggable="true"
                      :title="res.note || res.name"
                      @dragstart="onResourceDragStart($event, res)"
                      @dragend="onResourceDragEnd"
                      @dblclick="addResourceToCanvas(res)"
                    >
                      <span class="resource-kind" :class="'kind-' + res.kind">{{ kindLabel(res.kind) }}</span>
                      <div class="resource-item-main">
                        <span class="resource-name">{{ res.name }}</span>
                        <span v-if="res.note" class="resource-note">{{ res.note }}</span>
                      </div>
                      <span
                        v-if="res.kind === 'db_sql' && res.customSqlId && !res.customSqlId.startsWith('legacy-')"
                        class="resource-item-actions"
                        @mousedown.stop
                        @dblclick.stop
                      >
                        <button type="button" title="编辑自定义查询视图" @click.stop="openCustomSqlDialog(res)">✎</button>
                        <button type="button" class="danger" title="删除自定义查询视图" @click.stop="removeCustomSql(res)">×</button>
                      </span>
                    </div>
                  </div>
                </template>
                <template v-else-if="resourceTab === 'apis'">
                  <div v-if="!filteredApis.length" class="resource-empty">{{ resourceKeyword.trim() ? '未找到匹配的 API 接口资源' : '暂无可用的 API 接口资源，请先在「API 集成资源」中配置连接器端点' }}</div>
                  <div v-for="group in apiGroups" :key="group.name" class="resource-group">
                    <div class="resource-group-name">{{ group.name }}<span v-if="group.orgName"> · {{ group.orgName }}</span></div>
                    <div
                      v-for="res in group.items"
                      :key="res.id"
                      class="resource-item"
                      draggable="true"
                      :title="res.note || res.name"
                      @dragstart="onResourceDragStart($event, res)"
                      @dragend="onResourceDragEnd"
                      @dblclick="addResourceToCanvas(res)"
                    >
                      <span class="resource-kind kind-api">{{ res.method || 'API' }}</span>
                      <div class="resource-item-main">
                        <span class="resource-name">{{ res.name }}</span>
                        <span v-if="res.note" class="resource-note">{{ res.note }}</span>
                      </div>
                    </div>
                  </div>
                </template>
                <template v-else>
                  <div v-if="!filteredDocuments.length" class="resource-empty">{{ resourceKeyword.trim() ? '未找到匹配的文档库资源' : '暂无可用的文档分片资源，请先在「文档库资源」中上传并发布文档' }}</div>
                  <div v-for="group in docGroups" :key="group.name" class="resource-group">
                    <div class="resource-group-name">{{ group.name }}<span v-if="group.orgName"> · {{ group.orgName }}</span></div>
                    <div
                      v-for="res in group.items"
                      :key="res.id"
                      class="resource-item"
                      draggable="true"
                      :title="res.note || res.name"
                      @dragstart="onResourceDragStart($event, res)"
                      @dragend="onResourceDragEnd"
                      @dblclick="addResourceToCanvas(res)"
                    >
                      <span class="resource-kind kind-doc">分片</span>
                      <div class="resource-item-main">
                        <span class="resource-name">{{ res.name }}</span>
                        <span v-if="res.note" class="resource-note">{{ res.note }}</span>
                      </div>
                    </div>
                  </div>
                </template>
              </div>
            </div>
          </div>
        </transition>
      </el-tab-pane>

      <el-tab-pane label="数据库集成资源" name="db">
        <div class="embedded-resource-view">
          <DbIntegrationsView v-if="activeTab === 'db'" />
        </div>
      </el-tab-pane>
      <el-tab-pane label="API 集成资源" name="api">
        <div class="embedded-resource-view">
          <ApiIntegrationsView v-if="activeTab === 'api'" />
        </div>
      </el-tab-pane>
      <el-tab-pane label="文档库资源" name="documents">
        <div class="embedded-resource-view">
          <DocumentsView v-if="activeTab === 'documents'" />
        </div>
      </el-tab-pane>
    </el-tabs>

    <!-- 业务模型本体新建/编辑 -->
    <el-dialog v-model="ontologyDialogVisible" :title="editingOntologyId ? '编辑业务模型本体' : '新建业务模型本体'" width="560px" :close-on-click-modal="false">
      <el-form ref="ontologyFormRef" :model="ontologyForm" :rules="ontologyRules" label-width="100px">
        <el-form-item label="名称" prop="name">
          <el-input v-model="ontologyForm.name" maxlength="60" show-word-limit placeholder="例如：客户与合同业务模型本体" />
        </el-form-item>
        <el-form-item label="所属组织" prop="orgId">
          <el-tree-select
            v-model="ontologyForm.orgId"
            :data="orgTree"
            :props="ORG_TREE_PROPS"
            node-key="id"
            check-strictly
            clearable
            placeholder="不选择表示公共业务模型本体"
            style="width: 100%"
          />
          <div class="field-hint">{{ auth.isSuper ? '公共业务模型本体全站用户可见；选择组织后仅该组织及下级组织用户可见' : '普通管理员需选择自己管理的组织节点' }}</div>
        </el-form-item>
        <el-form-item label="用途说明">
          <el-input v-model="ontologyForm.description" type="textarea" :rows="2" maxlength="500" placeholder="描述该业务模型本体的业务范围与使用场景" />
        </el-form-item>
        <el-form-item label="业务负责人">
          <el-input v-model="ontologyForm.owner" maxlength="128" placeholder="业务/数据负责人（Owner），用于变更评审与定期复核" />
          <div class="field-hint">治理建议：明确负责人，发布后由负责人定期复核来源、口径与权限配置。</div>
        </el-form-item>
        <el-form-item label="语义描述">
          <el-input v-model="ontologyForm.semanticDescription" type="textarea" :rows="4" maxlength="2000" placeholder="用业务语言说明本体覆盖范围、核心实体、适用问题与调用约束，帮助 AI 理解并选择资源（发布门禁必填）" />
        </el-form-item>
        <el-form-item label="启用状态">
          <el-switch v-model="ontologyForm.enabled" active-text="启用" inactive-text="停用" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="ontologyDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="ontologySaving" @click="saveOntology">保存</el-button>
      </template>
    </el-dialog>

    <!-- 对象属性编辑 -->
    <el-dialog v-model="nodeDialogVisible" :title="nodeDialogTitle" width="1120px" :close-on-click-modal="false">
      <el-form label-width="96px" size="small">
        <el-row :gutter="14">
          <el-col :span="12">
            <el-form-item label="对象名称">
              <el-input v-model="nodeDraft.name" maxlength="120" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="类型">
              <el-input :model-value="kindLabel(nodeDraft.kind)" disabled />
            </el-form-item>
          </el-col>
        </el-row>
        <template v-if="nodeDraft.kind === 'entity'">
          <el-row :gutter="14">
            <el-col :span="8">
              <el-form-item label="实体标识">
                <el-input v-model="nodeDraft.entityCode" maxlength="80" placeholder="如 customer / order" />
              </el-form-item>
            </el-col>
            <el-col :span="8">
              <el-form-item label="负责人">
                <el-input v-model="nodeDraft.owner" maxlength="100" placeholder="业务/数据负责人" />
              </el-form-item>
            </el-col>
            <el-col :span="8">
              <el-form-item label="敏感级别">
                <el-select v-model="nodeDraft.sensitivity" clearable placeholder="选择敏感级别" style="width: 100%">
                  <el-option label="公开 public" value="public" />
                  <el-option label="内部 internal" value="internal" />
                  <el-option label="机密 confidential" value="confidential" />
                  <el-option label="受限 restricted" value="restricted" />
                </el-select>
              </el-form-item>
            </el-col>
          </el-row>
          <el-form-item label="同义词">
            <el-input v-model="nodeDraft.synonymsText" maxlength="400" placeholder="逗号分隔，例如：客户,顾客,customer；帮助 AI 把业务口语映射到实体" />
          </el-form-item>
          <div class="field-hint">治理要点：至少设置一个主键/标识字段；含敏感字段（在下方字段表勾选「敏感」）时必须选择敏感级别；通过「资源绑定」连线关联 DB/API/文档来源。</div>
        </template>
        <template v-if="nodeDraft.kind === 'action'">
          <el-row :gutter="14">
            <el-col :span="8">
              <el-form-item label="Action Key">
                <el-input v-model="nodeDraft.actionKey" maxlength="100" placeholder="如 approve_ticket" />
              </el-form-item>
            </el-col>
            <el-col :span="8">
              <el-form-item label="风险等级">
                <el-select v-model="nodeDraft.riskLevel" placeholder="选择风险等级" style="width: 100%">
                  <el-option label="只读 read" value="read" />
                  <el-option label="写入 write" value="write" />
                  <el-option label="外部 external" value="external" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :span="8">
              <el-form-item label="幂等键字段">
                <el-input v-model="nodeDraft.idempotencyKey" maxlength="100" placeholder="如 orderId / ticketId" />
              </el-form-item>
            </el-col>
          </el-row>
          <el-row :gutter="14">
            <el-col :span="8">
              <el-form-item label="API 连接器">
                <el-select v-model="nodeDraft.connectorId" filterable clearable placeholder="选择外部 API 连接器" style="width: 100%" @change="onActionConnectorChange">
                  <el-option v-for="c in actionConnectors" :key="c.id" :label="c.name + (c.orgName ? ' · ' + c.orgName : '')" :value="c.id" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :span="8">
              <el-form-item label="API 端点">
                <el-select v-model="nodeDraft.endpointName" filterable clearable placeholder="选择要调用的端点" style="width: 100%" @change="onActionEndpointChange">
                  <el-option v-for="ep in actionEndpoints" :key="ep.name" :label="ep.name + ' · ' + ep.method + ' ' + ep.path" :value="ep.name" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :span="8">
              <el-form-item label="人工审批">
                <el-switch v-model="nodeDraft.requiresApproval" active-text="需审批" inactive-text="免审批" />
              </el-form-item>
            </el-col>
          </el-row>
          <el-form-item label="审计字段">
            <el-input v-model="nodeDraft.auditFieldsText" maxlength="300" placeholder="逗号分隔，如 orderId,reason；记录在 Action 审计日志中" />
          </el-form-item>
          <div class="field-hint">治理要点：外部 Action 只能通过 API 执行；必须绑定连接器与端点、设置风险等级、开启人工审批并配置幂等键字段；下方字段表用于定义输入参数 schema（必填参数取消勾选「可空」）。</div>
        </template>
        <template v-if="nodeDraft.kind === 'metric'">
          <el-row :gutter="14">
            <el-col :span="8">
              <el-form-item label="指标 Key">
                <el-input v-model="nodeDraft.metricKey" maxlength="100" placeholder="如 payment_rate" />
              </el-form-item>
            </el-col>
            <el-col :span="8">
              <el-form-item label="单位">
                <el-input v-model="nodeDraft.unit" maxlength="32" placeholder="如 % / 元 / 天" />
              </el-form-item>
            </el-col>
            <el-col :span="8">
              <el-form-item label="来源实体">
                <el-select v-model="nodeDraft.sourceEntities" multiple clearable placeholder="选择参与计算的业务实体" style="width: 100%">
                  <el-option v-for="e in entityNodes" :key="e.id" :label="e.name" :value="e.id" />
                </el-select>
              </el-form-item>
            </el-col>
          </el-row>
          <el-form-item label="计算口径">
            <el-input v-model="nodeDraft.formula" maxlength="500" placeholder="如 SUM(payment.paidAmount) / SUM(order.amount)" />
          </el-form-item>
          <div class="field-hint">治理要点：指标口径统一汇总语言；AI 汇总时将调用 heti_ontology_metrics 遵循该公式。</div>
        </template>
        <template v-if="nodeDraft.kind === 'doc_section'">
          <el-form-item label="业务规则/SOP">
            <el-input v-model="nodeDraft.rulesText" type="textarea" :rows="3" maxlength="2000" placeholder="从文档中抽取可执行规则/口径/SOP，如：逾期超过30天需负责人审批" />
          </el-form-item>
          <el-form-item label="规则校对">
            <el-switch v-model="nodeDraft.rulesReviewed" active-text="已人工校对" inactive-text="待校对" />
          </el-form-item>
        </template>
        <el-form-item label="语义备注">
          <el-input v-model="nodeDraft.note" type="textarea" :rows="2" maxlength="1000" :placeholder="nodeDraft.kind === 'entity' ? '描述该业务实体的业务含义、范围与注意事项（发布门禁推荐完整）' : '描述该对象业务含义、用途与注意事项'" />
        </el-form-item>
        <el-form-item label="对象样例值">
          <el-input v-model="nodeSampleJson" type="textarea" :rows="2" class="mono-input" placeholder='可选，JSON 对象，例如 {"customer_id":"C001","name":"张三"}' />
        </el-form-item>
      </el-form>
      <div class="fields-editor-head">
        <span class="section-title-inline">
          {{ nodeDraft.kind === 'action' ? '输入参数 schema' : (nodeDraft.kind === 'entity' ? '属性/字段配置' : '字段配置') }}（{{ nodeDraft.fields.length }}）
        </span>
        <div class="fields-editor-actions">
          <el-button v-if="canPullApiFields" size="small" :icon="Refresh" @click="openFieldPullDialog">拉取字段匹配</el-button>
          <el-button size="small" :icon="Plus" @click="addFieldDraft">添加字段</el-button>
        </div>
      </div>
      <el-table :data="nodeDraft.fields" size="small" border max-height="340" style="width: 100%">
        <el-table-column label="字段名" min-width="110">
          <template #default="{ row }"><el-input v-model="row.name" size="small" /></template>
        </el-table-column>
        <el-table-column label="类型/属性" width="110">
          <template #default="{ row }"><el-input v-model="row.type" size="small" placeholder="varchar / number" /></template>
        </el-table-column>
        <el-table-column label="备注/语义" min-width="140">
          <template #default="{ row }"><el-input v-model="row.note" size="small" placeholder="业务含义与口径" /></template>
        </el-table-column>
        <el-table-column label="同义词" width="110">
          <template #default="{ row }"><el-input v-model="row.synonym" size="small" /></template>
        </el-table-column>
        <el-table-column label="来源字段" width="120">
          <template #default="{ row }"><el-input v-model="row.sourceField" size="small" placeholder="表列/接口字段" /></template>
        </el-table-column>
        <el-table-column label="单位" width="70">
          <template #default="{ row }"><el-input v-model="row.unit" size="small" /></template>
        </el-table-column>
        <el-table-column label="主键" width="66" align="center">
          <template #default="{ row }"><el-checkbox v-model="row.primaryKey" /></template>
        </el-table-column>
        <el-table-column label="可空" width="66" align="center">
          <template #default="{ row }"><el-checkbox v-model="row.nullable" /></template>
        </el-table-column>
        <el-table-column label="敏感" width="66" align="center">
          <template #default="{ row }"><el-checkbox v-model="row.sensitive" /></template>
        </el-table-column>
        <el-table-column label="样例值" min-width="110">
          <template #default="{ row }"><el-input v-model="row.sample" size="small" /></template>
        </el-table-column>
        <el-table-column label="约束规则" min-width="130">
          <template #default="{ row }"><el-input v-model="row.rules" size="small" placeholder="非空 / 正则 / 枚举..." /></template>
        </el-table-column>
        <el-table-column label="枚举值（逗号分隔）" min-width="130">
          <template #default="{ row }">
            <el-input :model-value="(row.enumValues || []).join(',')" size="small" @update:model-value="setFieldEnums(row, $event)" />
          </template>
        </el-table-column>
        <el-table-column label="值范围" width="140">
          <template #default="{ row }">
            <div class="range-inputs">
              <el-input v-model="row.min" size="small" placeholder="最小" />
              <span>~</span>
              <el-input v-model="row.max" size="small" placeholder="最大" />
            </div>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="56" fixed="right">
          <template #default="{ $index }">
            <el-button link type="danger" size="small" @click="removeFieldDraft($index)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <template #footer>
        <el-button @click="nodeDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="saveNodeEditor">保存对象属性</el-button>
      </template>
    </el-dialog>

    <!-- API 返回值字段拉取与匹配 -->
    <el-dialog v-model="fieldPullVisible" title="从 API 返回值拉取字段并匹配" width="920px" :close-on-click-modal="false">
      <div class="field-pull-head">
        <span class="muted">{{ fieldPullEndpointLabel }}</span>
      </div>
      <el-form label-width="100px" size="small">
        <el-form-item label="请求参数">
          <el-input v-model="fieldPullArgsText" type="textarea" :rows="3" class="mono-input" placeholder='已读取对象上配置的样例/参数值；可补充后拉取' />
        </el-form-item>
        <el-form-item label="数据字段路径">
          <el-input v-model="fieldPullRootPath" placeholder="留空自动读取 data 或列表数组字段；可手动指定 data、data.items 等" />
          <div class="field-hint">默认优先读取返回值中的 data / 列表数组字段结构；必要时可手动指定 JSON 路径并调整字段对应关系。</div>
        </el-form-item>
      </el-form>
      <div class="field-pull-toolbar">
        <el-button type="primary" size="small" :loading="fieldPullLoading" :icon="Refresh" @click="pullApiResponseFields">拉取并解析字段</el-button>
        <span v-if="fieldPullResult && fieldPullMapping.length" class="muted">
          数据路径：{{ fieldPullResult.rootPath || '（顶层）' }} · 类型：{{ fieldPullResult.dataKind || '-' }} · 字段 {{ fieldPullMapping.length }} 个
        </span>
      </div>
      <div v-if="fieldPullError" class="sql-check-result fail">{{ fieldPullError }}</div>
      <el-table v-if="fieldPullMapping.length" :data="fieldPullMapping" size="small" border max-height="300" style="width: 100%">
        <el-table-column prop="responseField" label="返回值字段" min-width="140" />
        <el-table-column prop="type" label="类型" width="90" />
        <el-table-column prop="sample" label="示例值" min-width="160" show-overflow-tooltip />
        <el-table-column label="匹配到当前字段" min-width="220">
          <template #default="{ row }">
            <el-select v-model="row.targetField" size="small" style="width: 100%">
              <el-option label="追加为新字段" value="__new__" />
              <el-option label="忽略该字段" value="__ignore__" />
              <el-option
                v-for="f in nodeDraft.fields"
                :key="f.id + '-' + f.name"
                :label="f.name + (f.sourceField ? '（' + f.sourceField + '）' : '')"
                :value="f.name"
              />
            </el-select>
          </template>
        </el-table-column>
      </el-table>
      <div v-else-if="fieldPullResult && !fieldPullLoading" class="schema-empty">未从返回值中解析到字段，可手动填写数据字段路径后重试。</div>
      <div v-if="fieldPullMapping.length" class="field-hint">
        默认按字段名/来源字段自动匹配；可手动调整对应关系。应用后会更新匹配字段的来源字段、类型与样例，未匹配项可追加为新字段。
      </div>
      <div v-if="fieldPullResult?.dataPreview !== undefined && fieldPullResult?.dataPreview !== null" class="field-pull-preview">
        <div class="sql-label">提取到的数据预览</div>
        <pre class="test-body mono">{{ formatJsonPreview(fieldPullResult.dataPreview) }}</pre>
      </div>
      <template #footer>
        <el-button @click="fieldPullVisible = false">取消</el-button>
        <el-button type="primary" :disabled="!fieldPullMapping.length" @click="applyFieldPullMapping">应用匹配</el-button>
      </template>
    </el-dialog>

    <!-- 关联线编辑 -->
    <el-dialog v-model="edgeDialogVisible" title="关联关系与来源绑定配置" width="560px" :close-on-click-modal="false">
      <el-form label-width="110px" size="small">
        <el-form-item label="关联方向">
          <span class="edge-direction">{{ edgeSourceName }} → {{ edgeTargetName }}</span>
        </el-form-item>
        <el-form-item label="连接锚点">
          <div class="edge-field-row">
            <el-select v-model="edgeForm.fromAnchor" style="width: 100%">
              <el-option v-for="a in ANCHOR_OPTIONS" :key="a.value" :label="'起点：' + a.label" :value="a.value" />
            </el-select>
            <span>→</span>
            <el-select v-model="edgeForm.toAnchor" style="width: 100%">
              <el-option v-for="a in ANCHOR_OPTIONS" :key="a.value" :label="'终点：' + a.label" :value="a.value" />
            </el-select>
          </div>
          <div class="field-hint">起点/终点锚点分别属于连线两端的对象，可用于整理连线走向与对齐。</div>
        </el-form-item>
        <el-form-item label="关系类型">
          <el-select v-model="edgeForm.relationType" style="width: 100%">
            <el-option label="业务关系（实体 ↔ 实体）" value="business" />
            <el-option label="资源绑定（实体 ↔ 数据库/API/文档）" value="binding" />
            <el-option label="规则口径（文档 ↔ 实体/动作）" value="rule" />
          </el-select>
          <div class="field-hint">实体与 DB/API/文档资源连线请选择「资源绑定」；实体之间分析关系选「业务关系」并填写连接字段；文档规则选「规则口径」。</div>
        </el-form-item>
        <el-form-item v-if="edgeForm.relationType === 'business' || edgeForm.relationType === 'binding'" label="连接字段">
          <div class="edge-field-row">
            <el-input v-model="edgeForm.fromField" placeholder="起点字段（fromField）" />
            <span>=</span>
            <el-input v-model="edgeForm.toField" placeholder="终点字段（toField / 实体属性）" />
          </div>
          <div class="field-hint">业务关系必填（join 键，治理发布阻断项）；资源绑定时可将实体属性映射到资源字段（如 customerId → customer_id），未填时按实体字段 sourceField 或同名字段映射。</div>
        </el-form-item>
        <template v-if="edgeForm.relationType !== 'rule'">
          <el-form-item label="关联基数">
            <el-select v-model="edgeForm.cardinality" style="width: 100%">
              <el-option label="1:1（一对一）" value="1:1" />
              <el-option label="1:N（一对多）" value="1:N" />
              <el-option label="N:1（多对一）" value="N:1" />
              <el-option label="N:N（多对多）" value="N:N" />
            </el-select>
          </el-form-item>
          <el-form-item label="连接方式">
            <el-select v-model="edgeForm.joinType" style="width: 100%">
              <el-option label="left（左连接，保留主实体）" value="left" />
              <el-option label="inner（内连接，仅匹配记录）" value="inner" />
            </el-select>
          </el-form-item>
        </template>
        <el-form-item label="跨源 ID 对齐">
          <el-input v-model="edgeForm.idAlignment" maxlength="300" placeholder="可选，例如：order.customerCode = crm.customerId；编码/单位/时区换算说明" />
        </el-form-item>
        <el-form-item label="意义备注">
          <el-input v-model="edgeForm.label" maxlength="100" placeholder="例如：客户拥有多份合同" />
        </el-form-item>
        <el-form-item label="关联描述">
          <el-input v-model="edgeForm.description" type="textarea" :rows="3" maxlength="1000" placeholder="详细说明两个对象之间的业务关系、关联字段与约束" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button v-if="edgeForm.id" type="danger" plain @click="removeEdge">删除连线</el-button>
        <el-button @click="edgeDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="saveEdgeEditor">保存</el-button>
      </template>
    </el-dialog>

    <!-- 画布对象数据预览（表 / 视图 / 自定义 SQL） -->
    <el-dialog v-model="nodePreviewVisible" :title="'数据预览 · ' + (nodePreviewNode?.name || '')" width="1040px" top="5vh" :close-on-click-modal="false">
      <div class="node-preview-head">
        <span class="muted">
          {{ nodePreviewNode?.kind === 'db_sql' ? '自定义 SQL 查询结果' : '表 / 视图数据' }}
          · 每页 {{ nodePreviewSize }} 条
        </span>
        <el-button size="small" :loading="nodePreviewLoading" @click="loadNodePreview(nodePreviewPage)">刷新</el-button>
      </div>
      <div v-if="nodePreviewError" class="sql-check-result fail">{{ nodePreviewError }}</div>
      <template v-else>
        <div v-if="nodePreviewLoading && !nodePreviewResult" class="schema-empty">正在读取预览数据…</div>
        <el-table
          v-else-if="nodePreviewResult?.columns?.length"
          :data="nodePreviewResult.rows || []"
          size="small"
          border
          max-height="420"
          style="width: 100%"
        >
          <el-table-column
            v-for="(c, idx) in nodePreviewResult.columns"
            :key="c + '-' + idx"
            :label="c"
            min-width="130"
            show-overflow-tooltip
          >
            <template #default="{ row }">{{ row[idx] }}</template>
          </el-table-column>
        </el-table>
        <div v-else class="schema-empty">暂无预览数据</div>
        <div v-if="nodePreviewResult?.success" class="preview-meta node-preview-meta">
          共 {{ nodePreviewResult.total ?? '-' }} 行 · 第 {{ nodePreviewResult.page || nodePreviewPage }} 页 · 耗时 {{ nodePreviewResult.elapsedMs ?? '-' }} ms
        </div>
        <div v-if="nodePreviewResult?.success && Number(nodePreviewResult.total || 0) > nodePreviewSize" class="sql-preview-pagination">
          <el-pagination
            v-model:current-page="nodePreviewPage"
            :page-size="nodePreviewSize"
            :total="Number(nodePreviewResult.total || 0)"
            layout="prev, pager, next"
            small
            background
            @current-change="loadNodePreview"
          />
        </div>
      </template>
    </el-dialog>

    <!-- 画布 API 对象在线测试 -->
    <el-dialog v-model="nodeApiTestVisible" :title="'API 在线测试 · ' + (nodeApiTestNode?.name || '')" width="760px" :close-on-click-modal="false">
      <div class="node-api-test-head">
        <span class="muted">{{ nodeApiTestNode?.sourceName || 'API 连接器' }}</span>
        <span class="mono">{{ nodeApiTestNode?.method || 'GET' }} {{ nodeApiTestNode?.path || '/' }}</span>
      </div>
      <el-form label-width="100px" size="small">
        <el-form-item label="请求参数">
          <el-input v-model="nodeApiTestArgsText" type="textarea" :rows="4" class="mono-input" placeholder='自动读取对象字段上已配置的样例值；未配置的参数需按需补充' />
          <div class="field-hint">请求参数仅读取字段配置中已填写的样例值（不会自动编造）；必填参数可在 JSON 中补充后重新测试。</div>
        </el-form-item>
        <el-form-item label="数据字段路径">
          <el-input v-model="nodeApiTestRootPath" placeholder="留空自动读取 data 或列表数组字段；可手动指定 data、data.items 等" />
          <div class="field-hint">返回 example：{"code":0,"data":{...}} 时默认读取 data 下的 JSON 或数组字段，而非顶层 code/message。</div>
        </el-form-item>
      </el-form>
      <div v-if="nodeApiTestResult" class="test-result" :class="nodeApiTestResult.success ? 'ok' : 'fail'">
        <div class="test-line">
          {{ nodeApiTestResult.success ? '联通正常' : '测试失败/异常' }} · HTTP {{ nodeApiTestResult.statusCode || '-' }} · {{ nodeApiTestResult.elapsedMs ?? '-' }} ms
        </div>
        <div class="test-url mono">{{ nodeApiTestResult.method || '' }} {{ nodeApiTestResult.url || '-' }}</div>
        <template v-if="nodeApiTestResult.dataPreview !== undefined && nodeApiTestResult.dataPreview !== null">
          <div class="test-url mono">
            数据路径：{{ nodeApiTestResult.rootPath || '（顶层）' }} · 类型：{{ nodeApiTestResult.dataKind || '-' }} · 字段 {{ (nodeApiTestResult.dataFields || []).length }} 个
            <span v-if="nodeApiTestResult.dataFields?.length">（{{ nodeApiTestResult.dataFields.map((f) => f.name).join(', ') }}）</span>
          </div>
          <pre class="test-body mono">{{ formatJsonPreview(nodeApiTestResult.dataPreview) }}</pre>
        </template>
        <pre v-else class="test-body mono">{{ nodeApiTestResult.error || nodeApiTestResult.dataError || nodeApiTestResult.bodyPreview || '(空响应)' }}</pre>
      </div>
      <template #footer>
        <el-button @click="nodeApiTestVisible = false">关闭</el-button>
        <el-button type="primary" :loading="nodeApiTestLoading" :icon="Connection" @click="runNodeApiTest">开始测试</el-button>
      </template>
    </el-dialog>

    <!-- 自定义查询视图（基于只读 SQL，存入数据库集成语义目录 customSql） -->
    <el-dialog v-model="customSqlDialogVisible" :title="customSqlForm.sqlId ? '编辑自定义查询视图' : '新增自定义查询视图'" width="1040px" top="5vh" :close-on-click-modal="false">
      <el-form ref="customSqlFormRef" :model="customSqlForm" :rules="customSqlRules" label-width="96px">
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="数据库连接" prop="templateId">
              <el-select v-model="customSqlForm.templateId" filterable placeholder="请选择已配置的数据库连接" style="width: 100%" :disabled="!!customSqlForm.sqlId" @change="onCustomSqlTemplateChange">
                <el-option v-for="tpl in customSqlTemplates" :key="tpl.id" :label="tpl.name + ' · ' + (tpl.databaseName || tpl.host || '')" :value="tpl.id" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="视图名称" prop="name">
              <el-input v-model="customSqlForm.name" maxlength="100" show-word-limit placeholder="例如：客户年度合同金额汇总" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="语义描述">
          <el-input v-model="customSqlForm.description" type="textarea" :rows="2" maxlength="500" placeholder="说明该查询视图的业务含义、口径与适用范围，供业务模型本体和 AI 理解" />
        </el-form-item>
      </el-form>

      <div class="sql-workbench">
        <div class="sql-workbench-head">
          <div class="schema-picker">
            <span class="sql-label">表 / 视图选取</span>
            <el-select
              v-model="selectedTableOrView"
              filterable
              clearable
              :loading="schemaLoading"
              :disabled="!customSqlForm.templateId"
              placeholder="选择当前库中的表或视图"
              style="width: 260px"
              @change="onSelectTableOrView"
            >
              <el-option v-for="t in customSqlSchema" :key="t.name" :label="t.name" :value="t.name" />
            </el-select>
            <el-button size="small" :disabled="!selectedTableOrView" @click="insertTableSql">插入 SQL</el-button>
            <el-button size="small" :loading="previewLoading" :disabled="!selectedTableOrView || !customSqlForm.templateId" @click="runTablePreview(1)">
              分页预览数据
            </el-button>
          </div>
          <div class="sql-actions">
            <el-button size="small" :loading="sqlChecking" @click="checkSql">语法检查</el-button>
            <el-button size="small" type="primary" :loading="previewLoading" @click="runSqlPreview(1)">执行预览</el-button>
          </div>
        </div>

        <el-row :gutter="12">
          <el-col :span="17">
            <div class="sql-editor-wrap">
              <textarea
                ref="sqlTextarea"
                v-model="customSqlForm.sql"
                class="sql-textarea"
                spellcheck="false"
                placeholder="SELECT ... FROM ... WHERE ..."
                @input="onSqlInput"
                @keydown="onSqlKeydown"
                @click="refreshSqlSuggestions(false)"
                @keyup="refreshSqlSuggestions(false)"
              ></textarea>
              <div v-if="sqlSuggestions.length" class="sql-suggestions">
                <span class="sql-suggestions-tip">输入提示 · Tab 采用第一项 · Esc 关闭</span>
                <button v-for="s in sqlSuggestions" :key="s" type="button" @mousedown.prevent="applySqlSuggestion(s)">{{ s }}</button>
              </div>
            </div>
            <div v-if="sqlCheckResult" class="sql-check-result" :class="sqlCheckResult.ok ? 'ok' : 'fail'">
              {{ sqlCheckResult.message }}
            </div>
            <div class="field-hint">
              仅支持 SELECT / WITH 只读查询；输入时自动提示 SQL 关键字、当前表字段名；Ctrl/⌘ + Space 显示提示，Tab 采用当前高亮提示，Esc 关闭；保存时会按已保存密码自动识别字段。
            </div>
          </el-col>
          <el-col :span="7">
            <div class="schema-columns-panel">
              <div class="schema-columns-title">
                {{ selectedTableOrView || '字段提示' }}
                <span v-if="selectedTableColumns.length">（{{ selectedTableColumns.length }}）</span>
              </div>
              <div v-if="schemaLoading" class="schema-empty">读取表/视图结构中…</div>
              <div v-else-if="!customSqlForm.templateId" class="schema-empty">请先选择数据库连接</div>
              <div v-else-if="!customSqlSchema.length" class="schema-empty">{{ customSqlSchemaMessage || '未读取到表/视图，请确认连接已保存密码且数据库可达' }}</div>
              <div v-else-if="!selectedTableColumns.length" class="schema-empty">选择左侧表/视图后可点击字段名插入 SQL</div>
              <div v-else class="schema-column-list">
                <button v-for="c in selectedTableColumns" :key="c.name" type="button" class="schema-column-item" @click="insertColumnSql(c.name)">
                  <span class="col-name">{{ c.name }}</span>
                  <span class="col-type">{{ c.type || 'field' }}</span>
                </button>
              </div>
            </div>
          </el-col>
        </el-row>

        <div class="sql-preview-panel">
          <div class="sql-preview-head">
            <span class="sql-label">{{ previewTitle || '数据预览' }}</span>
            <span v-if="previewResult?.success" class="preview-meta">
              共 {{ previewResult.total ?? '-' }} 行 · 第 {{ previewResult.page || previewPage }} 页 · 耗时 {{ previewResult.elapsedMs }} ms
            </span>
          </div>
          <div v-if="previewError" class="sql-check-result fail">{{ previewError }}</div>
          <el-table
            v-else-if="previewResult?.columns?.length"
            :data="previewRows"
            size="small"
            border
            max-height="220"
            style="width: 100%"
          >
            <el-table-column
              v-for="(c, idx) in previewResult.columns"
              :key="c + '-' + idx"
              :label="c"
              min-width="120"
              show-overflow-tooltip
            >
              <template #default="{ row }">{{ row[idx] }}</template>
            </el-table-column>
          </el-table>
          <div v-else class="schema-empty">选择表/视图点击「分页预览数据」，或输入 SQL 点击「执行预览」查看结果</div>
          <div v-if="previewResult?.success && Number(previewResult.total || 0) > previewSize" class="sql-preview-pagination">
            <el-pagination
              v-model:current-page="previewPage"
              :page-size="previewSize"
              :total="Number(previewResult.total || 0)"
              layout="prev, pager, next"
              small
              background
              @current-change="onPreviewPageChange"
            />
          </div>
        </div>
      </div>

      <template #footer>
        <el-button @click="customSqlDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="customSqlSaving" @click="saveCustomSql">保存</el-button>
      </template>
    </el-dialog>

    <!-- 治理中心抽屉：治理体检 / 7 步引导 / 发布门禁 / 反馈 / 版本 -->
    <el-drawer v-model="governanceDrawerVisible" title="治理中心" size="760px" :destroy-on-close="false">
      <div v-if="current && current.governance" class="gov-panel">
        <div class="gov-score-card">
          <div class="gov-score-main">
            <div class="gov-score-num">{{ current.governance.score ?? 0 }}</div>
            <div class="gov-score-sub">/ 100 · {{ current.governance.level || '待治理' }}</div>
          </div>
          <div class="gov-score-meta">
            <el-tag :type="(current.governance.blockerCount || 0) > 0 ? 'danger' : 'success'" size="small">
              阻断项 {{ current.governance.blockerCount ?? 0 }}
            </el-tag>
            <el-tag type="warning" size="small">提醒项 {{ current.governance.warningCount ?? 0 }}</el-tag>
            <el-tag size="small" effect="plain">{{ current.status === 'published' ? '已发布 ' + (current.version || '') : '草稿' }}</el-tag>
            <el-button size="small" :loading="governanceLoading" @click="refreshGovernance">重新体检</el-button>
            <el-button size="small" @click="exportGovernanceReport">导出治理报告</el-button>
            <el-button size="small" type="primary" :loading="publishing" @click="publishCurrent">发布</el-button>
          </div>
        </div>
        <div v-if="govOverview" class="gov-overview-strip">
          <span>全局平均治理分：<b>{{ govOverview.averageScore }}</b></span>
          <span>待审批 Action：<b>{{ govOverview.pendingActionRequests }}</b></span>
          <span>待处理反馈：<b>{{ govOverview.openFeedback }}</b></span>
        </div>
        <el-tabs v-model="governanceTab">
          <el-tab-pane label="治理体检" name="check">
            <div class="gov-section-title">落地治理 7 步引导</div>
            <ol class="canvas-guide-steps gov-guide">
              <li v-for="(step, si) in guideSteps" :key="step.key" :class="{ done: step.done }">
                <span class="step-index">{{ si + 1 }}</span>
                <span class="step-text"><b>{{ step.label }}</b><em v-if="step.hint"> · {{ step.hint }}</em></span>
              </li>
            </ol>
            <div class="gov-section-title">治理检查清单</div>
            <div class="gov-checklist">
              <div v-for="item in current.governance.checklist || []" :key="item.key" class="gov-check-item" :class="{ done: item.done }">
                <span class="gov-check-mark">{{ item.done ? '✓' : '○' }}</span>
                <div class="gov-check-body">
                  <div class="gov-check-label">{{ item.label }}</div>
                  <div class="gov-check-hint">{{ item.hint }}</div>
                </div>
              </div>
            </div>
            <div class="gov-section-title">
              待整改项（{{ (current.governance.todos || []).length }}）
              <el-tooltip content="阻断项必须清零才能发布；提醒项建议逐步完善，提升治理得分" placement="top">
                <span class="canvas-help-tip">为什么需要？</span>
              </el-tooltip>
            </div>
            <div v-if="!(current.governance.todos || []).length" class="gov-empty">暂无待整改项，治理状态良好。</div>
            <div v-else class="gov-todo-list">
              <div v-for="(todo, ti) in current.governance.todos || []" :key="ti" class="gov-todo" :class="todo.severity">
                <div class="gov-todo-main">
                  <el-tag :type="todo.severity === 'blocker' ? 'danger' : 'warning'" size="small" effect="light">
                    {{ todo.severity === 'blocker' ? '阻断' : '提醒' }}
                  </el-tag>
                  <span>{{ todo.message }}</span>
                  <span v-if="todo.targetName" class="gov-todo-target">· {{ todo.targetName }}</span>
                </div>
                <el-button
                  v-if="todo.targetType === 'node' || todo.targetType === 'edge'"
                  link
                  type="primary"
                  size="small"
                  @click="locateIssue(todo)"
                >
                  定位
                </el-button>
              </div>
            </div>
            <div v-if="current.governance.metrics" class="gov-metrics-grid">
              <div class="gov-metric"><span>实体绑定率</span><b>{{ current.governance.metrics.entityBindingRate ?? 0 }}%</b></div>
              <div class="gov-metric"><span>关系可计算率</span><b>{{ current.governance.metrics.relationComputableRate ?? 0 }}%</b></div>
              <div class="gov-metric"><span>字段语义覆盖率</span><b>{{ current.governance.metrics.fieldSemanticRate ?? 0 }}%</b></div>
              <div class="gov-metric"><span>文档规则标注率</span><b>{{ current.governance.metrics.docRuleRate ?? 0 }}%</b></div>
              <div class="gov-metric"><span>Action 审批审计率</span><b>{{ current.governance.metrics.actionGovernanceRate ?? 0 }}%</b></div>
              <div class="gov-metric"><span>指标口径数量</span><b>{{ current.governance.metrics.metricCount ?? 0 }}</b></div>
            </div>
          </el-tab-pane>
          <el-tab-pane label="用户反馈" name="feedback">
            <div class="gov-section-head">
              <span>AI 使用中的字段纠正 / 口径建议 / 数据缺口反馈</span>
              <el-button size="small" :loading="feedbackLoading" @click="loadFeedback">刷新</el-button>
            </div>
            <el-empty v-if="!feedbackItems.length" description="暂无用户反馈" :image-size="64" />
            <div v-for="fb in feedbackItems" :key="fb.id" class="gov-feedback-item">
              <div class="gov-feedback-head">
                <el-tag size="small" :type="fb.status === 'resolved' ? 'success' : 'warning'">
                  {{ fb.status === 'resolved' ? '已解决' : '待处理' }}
                </el-tag>
                <span class="gov-feedback-kind">{{ fb.kind }}</span>
                <span v-if="fb.entityName" class="muted">实体：{{ fb.entityName }}</span>
                <span v-if="fb.actionKey" class="muted">Action：{{ fb.actionKey }}</span>
                <span class="gov-feedback-user">{{ fb.createdByName || '' }}</span>
              </div>
              <div class="gov-feedback-content">{{ fb.content }}</div>
              <div v-if="fb.status !== 'resolved'" class="gov-feedback-actions">
                <el-button size="small" type="primary" plain @click="resolveFeedbackItem(fb)">标记已解决</el-button>
              </div>
            </div>
          </el-tab-pane>
          <el-tab-pane label="发布版本" name="versions">
            <div class="gov-section-head">
              <span>发布快照用于变更评审与回滚参考；请负责人定期复核数据新鲜度与规则</span>
              <div>
                <el-button size="small" :loading="versionsLoading" @click="loadVersions">刷新</el-button>
                <el-button size="small" type="success" plain @click="markReviewed">确认负责人复核</el-button>
              </div>
            </div>
            <el-empty v-if="!versions.length" description="尚未发布版本" :image-size="64" />
            <div v-for="v in versions" :key="v.id" class="gov-version-item">
              <div class="gov-version-main">
                <div>
                  <b>{{ v.version }}</b>
                  <el-tag v-if="v.active" size="small" type="success" effect="light" class="version-active-tag">当前生效</el-tag>
                  <span class="muted"> · {{ v.publishedBy || '管理员' }} · {{ formatTime(v.publishedAt) }}</span>
                  <span class="muted"> · {{ v.nodeCount ?? 0 }} 个对象 / {{ v.edgeCount ?? 0 }} 条关系</span>
                </div>
                <el-button
                  v-if="!v.active"
                  size="small"
                  type="warning"
                  plain
                  :loading="rollingBackVersionId === v.id"
                  @click="rollbackToVersion(v)"
                >设为生效</el-button>
              </div>
              <div v-if="v.note" class="gov-version-note">{{ v.note }}</div>
            </div>
          </el-tab-pane>
        </el-tabs>
      </div>
      <div v-else class="gov-empty">请选择业务模型本体后查看治理体检</div>
    </el-drawer>

    <!-- 模板选择 -->
    <el-dialog v-model="templateDialogVisible" title="基于治理模板创建业务模型本体" width="820px" :close-on-click-modal="false">
      <div class="template-grid">
        <div
          v-for="tpl in templates"
          :key="tpl.key"
          class="template-card"
          :class="{ active: selectedTemplateKey === tpl.key }"
          @click="selectedTemplateKey = tpl.key"
        >
          <div class="template-name">{{ tpl.name }}</div>
          <div class="template-desc">{{ tpl.description }}</div>
          <div class="template-meta">{{ tpl.nodeCount ?? 0 }} 个对象 · {{ tpl.edgeCount ?? 0 }} 条关系</div>
        </div>
      </div>
      <el-form label-width="96px" size="small" style="margin-top: 14px">
        <el-row :gutter="14">
          <el-col :span="12">
            <el-form-item label="本体名称">
              <el-input v-model="templateForm.name" maxlength="80" placeholder="留空使用模板名称" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="所属组织">
              <el-tree-select
                v-model="templateForm.orgId"
                :data="orgTree"
                :props="ORG_TREE_PROPS"
                node-key="id"
                check-strictly
                clearable
                placeholder="公共资源（仅超管可留空）"
                style="width: 100%"
              />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="负责人">
          <el-input v-model="templateForm.owner" maxlength="128" placeholder="业务/数据负责人" />
        </el-form-item>
        <div class="field-hint">模板包含实体、连接条件、文档规则、指标与 Action 示例；创建后请在画布中把示例资源替换为实际数据库/API/文档绑定，并完成发布门禁。</div>
      </el-form>
      <template #footer>
        <el-button @click="templateDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="templateCreating" :disabled="!selectedTemplateKey" @click="createFromTemplate">创建草稿</el-button>
      </template>
    </el-dialog>

    <!-- Action 审批与审计 -->
    <el-drawer v-model="actionDrawerVisible" title="Action 审批与审计中心" size="900px">
      <div class="action-panel">
        <div class="action-toolbar">
          <div class="action-status-filter">
            <el-button
              v-for="st in actionStatusFilters"
              :key="st.value"
              size="small"
              :type="actionStatusFilter === st.value ? 'primary' : 'default'"
              @click="changeActionStatusFilter(st.value)"
            >
              {{ st.label }}
            </el-button>
          </div>
          <el-button size="small" :icon="Refresh" :loading="actionLoading" @click="loadActionRequests">刷新</el-button>
        </div>
        <div class="field-hint">外部 Action 仅通过 API 执行：AI/用户提交草稿 → 管理员人工审批 → 申请人或管理员执行 → 审计留痕。审批前请核对参数、风险等级与幂等键。</div>
        <el-empty v-if="!actionRequests.length" description="暂无 Action 请求" :image-size="64" />
        <div v-for="req in actionRequests" :key="req.id" class="action-card">
          <div class="action-card-head">
            <div>
              <span class="action-name">{{ req.actionName || req.actionKey }}</span>
              <span class="action-onto muted"> · {{ req.ontologyName || req.ontologyId }}</span>
            </div>
            <el-tag :type="actionStatusType(req.status)" size="small">{{ actionStatusLabel(req.status) }}</el-tag>
          </div>
          <div class="action-card-meta">
            <el-tag size="small" effect="plain" :type="req.riskLevel === 'read' ? 'success' : (req.riskLevel === 'write' ? 'warning' : 'danger')">
              风险：{{ req.riskLevel || '-' }}
            </el-tag>
            <span>请求人：{{ req.requesterName || req.requesterId || '-' }}</span>
            <span>端点：{{ req.method || '' }} {{ req.path || req.endpointName || '-' }}</span>
            <span v-if="req.idempotencyKey">幂等键：{{ req.idempotencyKey }}</span>
            <span class="muted">{{ formatTime(req.createdAt) }}</span>
          </div>
          <div v-if="req.reason" class="action-reason">原因：{{ req.reason }}</div>
          <div class="action-args">
            参数：<code>{{ JSON.stringify(req.args || {}, null, 0) }}</code>
          </div>
          <div v-if="req.approvalNote" class="action-note">审批意见：{{ req.approvalNote }}</div>
          <div v-if="req.error" class="action-error">执行错误：{{ req.error }}</div>
          <div v-if="req.result" class="action-result">
            <details>
              <summary>查看执行回执</summary>
              <pre>{{ JSON.stringify(req.result, null, 2) }}</pre>
            </details>
          </div>
          <div class="action-card-actions">
            <el-button link size="small" @click="openAuditDialog(req)">审计日志</el-button>
            <template v-if="req.status === 'pending'">
              <el-button size="small" type="success" @click="approveActionRequest(req)">审批通过</el-button>
              <el-button size="small" type="danger" plain @click="rejectActionRequest(req)">拒绝</el-button>
            </template>
            <el-button
              v-if="req.status === 'approved'"
              size="small"
              type="primary"
              :loading="actionExecutingId === req.id"
              @click="executeActionRequestItem(req)"
            >
              经 API 执行
            </el-button>
          </div>
        </div>
      </div>
    </el-drawer>

    <el-dialog v-model="auditDialogVisible" title="Action 全链路审计日志" width="660px">
      <div class="audit-head">
        <b>{{ auditActionTitle }}</b>
        <el-button size="small" :loading="auditLoading" @click="reloadAudit">刷新</el-button>
      </div>
      <el-empty v-if="!auditItems.length" description="暂无审计记录" :image-size="56" />
      <div v-for="au in auditItems" :key="au.id" class="audit-item">
        <el-tag size="small" effect="plain">{{ au.event }}</el-tag>
        <div class="audit-detail">{{ au.detail }}</div>
        <div class="audit-meta">{{ au.actorName || au.actorId || au.actorType }} · {{ formatTime(au.createdAt) }}</div>
      </div>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { ArrowLeft, ArrowRight, Close, Coin, Connection, FolderOpened, FullScreen, Plus, Refresh, ScaleToOriginal, Search, Tickets } from '@element-plus/icons-vue'
import { dbTemplatesApi, ontologyApi, orgsApi } from '@/api'
import type {
  DbTemplate,
  OntologyActionAudit,
  OntologyActionRequest,
  OntologyDbSchemaTable,
  OntologyDetail,
  OntologyEdge,
  OntologyFeedbackItem,
  OntologyField,
  OntologyGovernanceIssue,
  OntologyGovernanceOverview,
  OntologyGraph,
  OntologyNode,
  OntologyResourceCenter,
  OntologyResourceItem,
  OntologySqlPreviewResult,
  OntologySummary,
  OntologyTemplateItem,
  OrgNode,
} from '@/api/types'
import { ORG_TREE_PROPS } from '@/utils/org'
import { useAuthStore } from '@/stores/auth'
import DbIntegrationsView from './DbIntegrationsView.vue'
import ApiIntegrationsView from './ApiIntegrationsView.vue'
import DocumentsView from './DocumentsView.vue'

type TabName = 'ontology' | 'db' | 'api' | 'documents'
const TAB_NAMES: TabName[] = ['ontology', 'db', 'api', 'documents']

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

function tabFromQuery(): TabName {
  const t = String(route.query.tab || 'ontology')
  return (TAB_NAMES as string[]).includes(t) ? (t as TabName) : 'ontology'
}
const activeTab = ref<TabName>(tabFromQuery())
watch(
  () => route.query.tab,
  () => { activeTab.value = tabFromQuery() }
)
function onTabChange(name: string | number) {
  activeTab.value = name as TabName
  if (route.query.tab !== activeTab.value) {
    router.replace({ path: '/ontology', query: { tab: activeTab.value } })
  }
}

// ------------------------------------------------------------------ 组织
const orgTree = ref<OrgNode[]>([])
async function loadOrgs() {
  try { orgTree.value = await orgsApi.tree() } catch { orgTree.value = [] }
}

// ------------------------------------------------------------------ 业务模型本体列表
const summaries = ref<OntologySummary[]>([])
const listTotal = ref(0)
const listPage = ref(1)
const listSize = ref(6)
const keyword = ref('')
const listLoading = ref(false)
const listCollapsed = ref(false)

async function loadSummaries() {
  listLoading.value = true
  try {
    const res = await ontologyApi.list({
      page: listPage.value,
      size: listSize.value,
      keyword: keyword.value.trim() || undefined,
    })
    summaries.value = res.items
    listTotal.value = res.total
    if (res.items.length === 0 && res.total > 0 && listPage.value > 1) {
      listPage.value = Math.max(1, Math.ceil(res.total / listSize.value))
      await loadSummaries()
    }
  } finally {
    listLoading.value = false
  }
}
function handleSearch() {
  listPage.value = 1
  loadSummaries()
}

// 业务模型本体新建/编辑
const ontologyDialogVisible = ref(false)
const ontologySaving = ref(false)
const ontologyFormRef = ref<FormInstance>()
const editingOntologyId = ref<string | null>(null)
const ontologyForm = reactive({
  name: '',
  description: '',
  semanticDescription: '',
  orgId: '',
  enabled: true,
  owner: '',
})
const ontologyRules: FormRules = {
  name: [{ required: true, message: '请输入业务模型本体名称', trigger: 'blur' }],
}
function resetOntologyForm() {
  ontologyForm.name = ''
  ontologyForm.description = ''
  ontologyForm.semanticDescription = ''
  ontologyForm.orgId = ''
  ontologyForm.enabled = true
  ontologyForm.owner = ''
}
function openCreateOntology() {
  editingOntologyId.value = null
  resetOntologyForm()
  if (!auth.isSuper && !ontologyForm.orgId && auth.orgIds.length) ontologyForm.orgId = auth.orgIds[0]
  ontologyDialogVisible.value = true
}
function openEditOntology(row: OntologySummary) {
  editingOntologyId.value = row.id
  ontologyForm.name = row.name
  ontologyForm.description = row.description || ''
  ontologyForm.semanticDescription = row.semanticDescription || ''
  ontologyForm.orgId = row.orgId || ''
  ontologyForm.enabled = row.enabled !== false
  ontologyForm.owner = row.owner || ''
  ontologyDialogVisible.value = true
}
async function saveOntology() {
  if (!ontologyFormRef.value) return
  await ontologyFormRef.value.validate()
  ontologySaving.value = true
  try {
    const payload = {
      name: ontologyForm.name.trim(),
      description: ontologyForm.description.trim(),
      semanticDescription: ontologyForm.semanticDescription.trim(),
      orgId: ontologyForm.orgId || '',
      enabled: ontologyForm.enabled,
      owner: ontologyForm.owner.trim(),
    }
    if (editingOntologyId.value) {
      await ontologyApi.update(editingOntologyId.value, payload)
      ElMessage.success('业务模型本体已更新')
      ontologyDialogVisible.value = false
      await loadSummaries()
      if (current.value?.id === editingOntologyId.value) {
        await loadDetail(editingOntologyId.value)
      }
    } else {
      const res = await ontologyApi.create(payload)
      ElMessage.success('业务模型本体已创建')
      ontologyDialogVisible.value = false
      await loadSummaries()
      if (res?.id) await loadDetail(res.id)
    }
  } finally {
    ontologySaving.value = false
  }
}
async function removeOntology(row: OntologySummary) {
  await ElMessageBox.confirm(`确认删除业务模型本体「${row.name}」？画布中的对象与关联关系将一并删除。`, '删除业务模型本体', {
    type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消',
  })
  await ontologyApi.remove(row.id)
  ElMessage.success('已删除')
  if (current.value?.id === row.id) {
    current.value = null
    graph.value = { nodes: [], edges: [] }
  }
  await loadSummaries()
  if (!current.value && summaries.value.length) await loadDetail(summaries.value[0].id)
}

// ------------------------------------------------------------------ 画布数据
const current = ref<OntologyDetail | null>(null)
const detailLoading = ref(false)
const graph = ref<OntologyGraph>({ nodes: [], edges: [] })
const selectedNodeId = ref('')
const selectedEdgeId = ref('')
const saving = ref(false)
const resourceDrawerVisible = ref(false)
const resourceTab = ref<'databases' | 'apis' | 'documents'>('databases')
const maximized = ref(false)
let draggingResource = false
const NODE_W = 260
const NODE_H = 188
const ANCHORS = [
  { id: 'tl', x: 24, y: 0 },
  { id: 'tr', x: NODE_W - 24, y: 0 },
  { id: 'r', x: NODE_W, y: NODE_H / 2 },
  { id: 'br', x: NODE_W - 24, y: NODE_H },
  { id: 'bl', x: 24, y: NODE_H },
  { id: 'l', x: 0, y: NODE_H / 2 },
] as const
const ANCHOR_OPTIONS = [
  { value: 'tl', label: '左上（tl）' },
  { value: 'tr', label: '右上（tr）' },
  { value: 'r', label: '右侧（r）' },
  { value: 'br', label: '右下（br）' },
  { value: 'bl', label: '左下（bl）' },
  { value: 'l', label: '左侧（l）' },
]

function toggleMaximized() {
  maximized.value = !maximized.value
}
function handleMaxKeydown(e: KeyboardEvent) {
  if (e.key === 'Escape' && maximized.value) maximized.value = false
}
function handleOutsideMouseDown(e: MouseEvent) {
  if (!resourceDrawerVisible.value || draggingResource) return
  const target = e.target as HTMLElement | null
  if (target?.closest('.resource-drawer-panel') || target?.closest('.resource-drawer-trigger')) return
  resourceDrawerVisible.value = false
}

function normalizeField(f: Partial<OntologyField>, index: number): OntologyField {
  return {
    id: f.id || `field-${Date.now()}-${index}`,
    name: f.name || `字段${index + 1}`,
    type: f.type || '',
    note: f.note || '',
    nullable: f.nullable !== false,
    primaryKey: !!f.primaryKey,
    sample: f.sample || '',
    rules: f.rules || '',
    enumValues: Array.isArray(f.enumValues) ? f.enumValues : [],
    min: f.min || '',
    max: f.max || '',
    synonym: f.synonym || '',
    unit: f.unit || '',
    sensitive: !!f.sensitive,
    sourceField: f.sourceField || '',
  }
}
function normalizeGraphData(raw: OntologyGraph | undefined): OntologyGraph {
  const nodes = (raw?.nodes || []).map((n, idx) => ({
    ...n,
    id: n.id || `node-${idx}`,
    x: Number(n.x ?? 120 + idx * 40),
    y: Number(n.y ?? 100 + idx * 30),
    fields: (n.fields || []).map((f, fi) => normalizeField(f, fi)),
    sampleValues: n.sampleValues || {},
  }))
  const edges = (raw?.edges || []).map((e, idx) => ({
    ...e,
    id: e.id || `edge-${idx}`,
    cardinality: e.cardinality || '1:N',
    label: e.label || '',
    description: e.description || '',
    relationType: e.relationType || (e as OntologyEdge & { relationType?: string }).relationType || 'business',
    fromField: e.fromField || '',
    toField: e.toField || '',
    joinType: e.joinType || 'left',
    idAlignment: e.idAlignment || '',
    offsetX: Number(e.offsetX ?? 0),
    offsetY: Number(e.offsetY ?? 0),
  }))
  return { nodes, edges }
}
async function loadDetail(id: string) {
  detailLoading.value = true
  try {
    const data = await ontologyApi.get(id)
    current.value = data
    graph.value = normalizeGraphData(data.graph)
    selectedNodeId.value = ''
    selectedEdgeId.value = ''
    connectDrag.value = null
    resetView()
  } finally {
    detailLoading.value = false
  }
}
function selectOntology(row: OntologySummary) {
  if (current.value?.id === row.id) return
  void loadDetail(row.id)
}

// 缩放与平移
const canvasEl = ref<HTMLDivElement | null>(null)
const zoom = ref(1)
const pan = reactive({ x: 0, y: 0 })
function zoomIn() { zoom.value = Math.min(2, Number((zoom.value + 0.1).toFixed(2))) }
function zoomOut() { zoom.value = Math.max(0.4, Number((zoom.value - 0.1).toFixed(2))) }
function resetView() { zoom.value = 1; pan.x = 0; pan.y = 0 }
function onCanvasWheel(e: WheelEvent) {
  if (e.deltaY < 0) zoomIn()
  else zoomOut()
}

interface DragState { nodeId: string; startX: number; startY: number; originX: number; originY: number }
let dragState: DragState | null = null
function startNodeDrag(e: MouseEvent, node: OntologyNode) {
  e.preventDefault()
  selectedNodeId.value = node.id
  selectedEdgeId.value = ''
  dragState = {
    nodeId: node.id,
    startX: e.clientX,
    startY: e.clientY,
    originX: node.x,
    originY: node.y,
  }
  window.addEventListener('mousemove', onNodeDragMove)
  window.addEventListener('mouseup', endNodeDrag)
}
function onNodeDragMove(e: MouseEvent) {
  if (!dragState) return
  const node = graph.value.nodes.find((n) => n.id === dragState?.nodeId)
  if (!node) return
  node.x = Math.round(dragState.originX + (e.clientX - dragState.startX) / zoom.value)
  node.y = Math.round(dragState.originY + (e.clientY - dragState.startY) / zoom.value)
}
function endNodeDrag() {
  dragState = null
  window.removeEventListener('mousemove', onNodeDragMove)
  window.removeEventListener('mouseup', endNodeDrag)
}

interface PanState { startX: number; startY: number; originX: number; originY: number }
let panState: PanState | null = null
function onCanvasMouseDown(e: MouseEvent) {
  if (e.button !== 0) return
  panState = { startX: e.clientX, startY: e.clientY, originX: pan.x, originY: pan.y }
  window.addEventListener('mousemove', onCanvasPanMove)
  window.addEventListener('mouseup', endCanvasPan)
}
function onCanvasPanMove(e: MouseEvent) {
  if (!panState) return
  pan.x = panState.originX + (e.clientX - panState.startX)
  pan.y = panState.originY + (e.clientY - panState.startY)
}
function endCanvasPan() {
  panState = null
  window.removeEventListener('mousemove', onCanvasPanMove)
  window.removeEventListener('mouseup', endCanvasPan)
}
function onCanvasClick() {
  selectedNodeId.value = ''
  selectedEdgeId.value = ''
}

function kindLabel(kind: string | undefined): string {
  const map: Record<string, string> = {
    db_table: '数据表',
    db_view: '视图',
    db_sql: '自定义SQL',
    api_endpoint: 'API接口',
    doc_section: '文档分片',
    custom: '自定义对象',
  }
  return map[kind || ''] || '资源对象'
}

function nodeFromResource(res: OntologyResourceItem, x: number, y: number): OntologyNode {
  const stamp = `${Date.now()}-${Math.floor(Math.random() * 1000)}`
  return {
    id: `node-${stamp}`,
    kind: res.kind || 'custom',
    name: res.name || '未命名对象',
    note: res.note || '',
    sourceId: res.sourceId || '',
    sourceName: res.sourceName || '',
    sourceKind: res.sourceKind || '',
    sql: res.sql || '',
    method: res.method || '',
    path: res.path || '',
    baseUrl: res.baseUrl || '',
    sectionId: res.sectionId || '',
    preview: res.preview || '',
    x: Math.round(x),
    y: Math.round(y),
    fields: (res.fields || []).map((f, idx) => normalizeField(f, idx)),
    sampleValues: {},
  }
}

function onResourceDragStart(e: DragEvent, res: OntologyResourceItem) {
  draggingResource = true
  if (!e.dataTransfer) return
  e.dataTransfer.effectAllowed = 'copy'
  const payload = JSON.stringify(res)
  e.dataTransfer.setData('application/json', payload)
  e.dataTransfer.setData('text/plain', payload)
}
function onResourceDragEnd() {
  draggingResource = false
}
function onCanvasDrop(e: DragEvent) {
  draggingResource = false
  if (!current.value || !canvasEl.value) return
  e.preventDefault()
  const raw = e.dataTransfer?.getData('application/json') || e.dataTransfer?.getData('text/plain')
  if (!raw) return
  try {
    const res = JSON.parse(raw) as OntologyResourceItem
    const rect = canvasEl.value.getBoundingClientRect()
    const x = (e.clientX - rect.left - pan.x) / zoom.value - 120
    const y = (e.clientY - rect.top - pan.y) / zoom.value - 50
    addNode(nodeFromResource(res, x, y))
  } catch {
    // ignore invalid payload
  }
}
function addResourceToCanvas(res: OntologyResourceItem) {
  if (!current.value) {
    ElMessage.warning('请先选择或新建一个业务模型本体')
    return
  }
  let x = 160
  let y = 100
  if (canvasEl.value) {
    const rect = canvasEl.value.getBoundingClientRect()
    x = (rect.width / 2 - pan.x) / zoom.value - 120
    y = (rect.height / 2 - pan.y) / zoom.value - 50
  }
  addNode(nodeFromResource(res, x + graph.value.nodes.length * 16, y + graph.value.nodes.length * 12))
}
function addNode(node: OntologyNode) {
  graph.value.nodes.push(node)
  selectedNodeId.value = node.id
  selectedEdgeId.value = ''
}
function onNodeClick(node: OntologyNode) {
  selectedNodeId.value = node.id
  selectedEdgeId.value = ''
}
async function removeNode(node: OntologyNode) {
  await ElMessageBox.confirm(`确定从画布中移除对象「${node.name}」及其关联线吗？`, '移除对象', {
    type: 'warning', confirmButtonText: '移除', cancelButtonText: '取消',
  })
  graph.value.nodes = graph.value.nodes.filter((n) => n.id !== node.id)
  graph.value.edges = graph.value.edges.filter((e) => e.from !== node.id && e.to !== node.id)
  if (selectedNodeId.value === node.id) selectedNodeId.value = ''
  if (connectDrag.value?.fromNodeId === node.id) cancelConnectDrag()
}

// 画布对象数据预览 / API 在线测试
const nodePreviewVisible = ref(false)
const nodePreviewNode = ref<OntologyNode | null>(null)
const nodePreviewLoading = ref(false)
const nodePreviewError = ref('')
const nodePreviewResult = ref<OntologySqlPreviewResult | null>(null)
const nodePreviewPage = ref(1)
const nodePreviewSize = ref(10)
function canPreviewNode(node: OntologyNode): boolean {
  return node.kind === 'db_table' || node.kind === 'db_view' || node.kind === 'db_sql'
}
function canTestApiNode(node: OntologyNode): boolean {
  return node.kind === 'api_endpoint' || node.kind === 'action'
}
function openNodePreview(node: OntologyNode) {
  nodePreviewNode.value = node
  nodePreviewPage.value = 1
  nodePreviewResult.value = null
  nodePreviewError.value = ''
  nodePreviewVisible.value = true
  void loadNodePreview(1)
}
async function loadNodePreview(page = 1) {
  const node = nodePreviewNode.value
  if (!node) return
  nodePreviewPage.value = page
  nodePreviewLoading.value = true
  nodePreviewError.value = ''
  try {
    const templateId = node.sourceId || ''
    if (!templateId) {
      nodePreviewResult.value = null
      nodePreviewError.value = '该对象未绑定数据库连接，请先配置资源来源'
      return
    }
    let res: OntologySqlPreviewResult
    if (node.kind === 'db_sql') {
      const sql = (node.sql || '').trim()
      if (!sql) {
        nodePreviewResult.value = null
        nodePreviewError.value = '该自定义 SQL 对象缺少查询语句'
        return
      }
      res = await ontologyApi.previewCustomSql({ templateId, sql, page, size: nodePreviewSize.value })
    } else {
      res = await ontologyApi.previewDbTable(templateId, { table: node.name, page, size: nodePreviewSize.value })
    }
    nodePreviewResult.value = res
    if (res.success === false) nodePreviewError.value = res.error || '读取预览数据失败'
  } catch (e) {
    nodePreviewResult.value = null
    nodePreviewError.value = String((e as { response?: { data?: { message?: string } } }).response?.data?.message || e || '读取预览数据失败')
  } finally {
    nodePreviewLoading.value = false
  }
}

interface OntologyApiTestResult {
  success: boolean
  statusCode?: number
  elapsedMs?: number
  bodyPreview?: string
  error?: string
  url?: string
  method?: string
  rootPath?: string
  dataKind?: string
  dataFields?: { name: string; type: string; sample: string }[]
  dataPreview?: unknown
  dataRowCount?: number
  dataError?: string
}
interface FieldPullMapping {
  responseField: string
  type: string
  sample: string
  targetField: string
}
const nodeApiTestVisible = ref(false)
const nodeApiTestNode = ref<OntologyNode | null>(null)
const nodeApiTestLoading = ref(false)
const nodeApiTestArgsText = ref('{}')
const nodeApiTestRootPath = ref('')
const nodeApiTestResult = ref<OntologyApiTestResult | null>(null)
function formatJsonPreview(v: unknown): string {
  if (v === null || v === undefined) return ''
  if (typeof v === 'string') return v
  try { return JSON.stringify(v, null, 2) } catch { return String(v) }
}
function buildArgsFromFields(fields: OntologyField[], sampleValues?: Record<string, string>): Record<string, string> {
  const args: Record<string, string> = {}
  for (const f of fields) {
    const value = sampleValues?.[f.name] ?? f.sample
    if (value !== undefined && String(value).trim() !== '') args[f.name] = String(value)
  }
  return args
}
function buildDefaultApiArgs(node: OntologyNode): string {
  return JSON.stringify(buildArgsFromFields(node.fields || [], node.sampleValues), null, 2)
}
function parseArgsJsonText(text: string): Record<string, unknown> | null {
  const trimmed = text.trim()
  if (!trimmed) return {}
  try {
    const parsed = JSON.parse(trimmed) as unknown
    if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) return parsed as Record<string, unknown>
    ElMessage.warning('请求参数需为 JSON 对象')
    return null
  } catch {
    ElMessage.warning('请求参数不是合法 JSON')
    return null
  }
}
function openNodeApiTest(node: OntologyNode) {
  nodeApiTestNode.value = node
  nodeApiTestArgsText.value = buildDefaultApiArgs(node)
  nodeApiTestRootPath.value = ''
  nodeApiTestResult.value = null
  nodeApiTestVisible.value = true
}
async function runNodeApiTest() {
  const node = nodeApiTestNode.value
  if (!node) return
  const args = parseArgsJsonText(nodeApiTestArgsText.value)
  if (args === null) return
  const connectorId = node.sourceId || ''
  const endpointName = node.kind === 'action' ? (node.endpointName || node.name) : node.name
  if (!connectorId) {
    ElMessage.warning('该 API 对象未绑定连接器，请先配置资源来源')
    return
  }
  nodeApiTestLoading.value = true
  nodeApiTestResult.value = null
  try {
    const res = await ontologyApi.apiTest({
      connectorId,
      endpointName,
      args,
      rootPath: nodeApiTestRootPath.value.trim() || undefined,
    })
    nodeApiTestResult.value = res
    if (res.success) ElMessage.success('API 在线测试成功')
    else ElMessage.warning('API 已响应但测试异常，请查看结果')
  } catch (e) {
    const data = (e as { response?: { data?: { message?: string } } }).response?.data
    nodeApiTestResult.value = {
      success: false, statusCode: 0, elapsedMs: 0, bodyPreview: '',
      error: data?.message || 'API 在线测试失败', url: '',
      method: node.method || 'GET',
    }
  } finally {
    nodeApiTestLoading.value = false
  }
}

// API 返回值字段拉取与匹配
const fieldPullVisible = ref(false)
const fieldPullLoading = ref(false)
const fieldPullArgsText = ref('')
const fieldPullRootPath = ref('')
const fieldPullError = ref('')
const fieldPullResult = ref<OntologyApiTestResult | null>(null)
const fieldPullMapping = ref<FieldPullMapping[]>([])
const canPullApiFields = computed(() => nodeDraft.kind === 'action' || nodeDraft.kind === 'api_endpoint')
const fieldPullEndpointLabel = computed(() => {
  const conn = actionConnectors.value.find((c) => c.id === nodeDraft.connectorId)
  const ep = nodeDraft.kind === 'action' ? (nodeDraft.endpointName || nodeDraft.name) : nodeDraft.name
  return `${conn?.name || nodeDraft.connectorId || '未绑定连接器'} · ${nodeDraft.method || 'GET'} ${nodeDraft.path || '/'} · ${ep || '未配置端点'}`
})
function normalizeFieldKey(v: string): string {
  return v.toLowerCase().replace(/[^a-z0-9\u4e00-\u9fa5]/g, '')
}
function guessTargetField(responseField: string): string {
  const key = normalizeFieldKey(responseField)
  if (!key) return '__new__'
  const hit = nodeDraft.fields.find((f) =>
    normalizeFieldKey(f.name) === key ||
    normalizeFieldKey(f.sourceField || '') === key ||
    (f.synonym || '').split(/[,，|]/).some((s) => normalizeFieldKey(s) === key),
  )
  return hit ? hit.name : '__new__'
}
function draftApiArgsText(): string {
  const sampleValues: Record<string, string> = {}
  try {
    const text = nodeSampleJson.value.trim()
    if (text) {
      const parsed = JSON.parse(text) as unknown
      if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
        Object.entries(parsed as Record<string, unknown>).forEach(([k, v]) => { sampleValues[k] = String(v) })
      }
    }
  } catch { /* ignore */ }
  return JSON.stringify(buildArgsFromFields(nodeDraft.fields, sampleValues), null, 2)
}
function openFieldPullDialog() {
  fieldPullArgsText.value = draftApiArgsText()
  fieldPullRootPath.value = ''
  fieldPullError.value = ''
  fieldPullResult.value = null
  fieldPullMapping.value = []
  fieldPullVisible.value = true
}
async function pullApiResponseFields() {
  const connectorId = nodeDraft.connectorId || ''
  const endpointName = nodeDraft.kind === 'action' ? (nodeDraft.endpointName || nodeDraft.name) : nodeDraft.name
  if (!connectorId) {
    fieldPullError.value = '请先为对象绑定 API 连接器'
    return
  }
  if (!endpointName) {
    fieldPullError.value = '请先配置 API 端点'
    return
  }
  const args = parseArgsJsonText(fieldPullArgsText.value)
  if (args === null) return
  fieldPullLoading.value = true
  fieldPullError.value = ''
  try {
    const res = await ontologyApi.apiTest({
      connectorId,
      endpointName,
      args,
      rootPath: fieldPullRootPath.value.trim() || undefined,
    })
    fieldPullResult.value = res
    const fields = res.dataFields || []
    fieldPullMapping.value = fields.map((f) => ({
      responseField: f.name,
      type: f.type || 'string',
      sample: f.sample || '',
      targetField: guessTargetField(f.name),
    }))
    if (!fields.length) {
      fieldPullError.value = res.dataError || res.error || '未从返回值中解析到字段，可手动指定数据字段路径后重试'
    }
  } catch (e) {
    const data = (e as { response?: { data?: { message?: string } } }).response?.data
    fieldPullResult.value = null
    fieldPullMapping.value = []
    fieldPullError.value = data?.message || '拉取字段失败'
  } finally {
    fieldPullLoading.value = false
  }
}
function applyFieldPullMapping() {
  let matched = 0
  let added = 0
  let ignored = 0
  for (const item of fieldPullMapping.value) {
    if (item.targetField === '__ignore__') {
      ignored++
      continue
    }
    const responseField = item.responseField.trim()
    if (item.targetField === '__new__') {
      const fieldName = responseField || `字段${nodeDraft.fields.length + 1}`
      const existing = nodeDraft.fields.find((f) => f.name === fieldName)
      if (existing) {
        existing.sourceField = responseField
        if (!existing.type) existing.type = item.type || 'string'
        if (!existing.sample) existing.sample = item.sample || ''
        if (!existing.note) existing.note = `接口字段 ${responseField}`
        matched++
      } else {
        nodeDraft.fields.push(normalizeField({
          name: fieldName,
          type: item.type || 'string',
          note: `接口字段 ${responseField}`,
          sample: item.sample || '',
          sourceField: responseField,
        }, nodeDraft.fields.length))
        added++
      }
    } else {
      const target = nodeDraft.fields.find((f) => f.name === item.targetField)
      if (!target) continue
      target.sourceField = responseField
      if (!target.type) target.type = item.type || 'string'
      if (!target.sample) target.sample = item.sample || ''
      if (!target.note) target.note = `接口字段 ${responseField}`
      matched++
    }
  }
  fieldPullVisible.value = false
  ElMessage.success(`字段匹配完成：匹配 ${matched} 个，新增 ${added} 个${ignored ? `，忽略 ${ignored} 个` : ''}`)
}

function anchorPoint(node: OntologyNode, anchorId?: string) {
  const anchor = ANCHORS.find((a) => a.id === anchorId)
  if (!anchor) return { x: node.x + NODE_W / 2, y: node.y + NODE_H / 2 }
  return { x: node.x + anchor.x, y: node.y + anchor.y }
}

// 锚点拖拽连线
interface ConnectDrag { fromNodeId: string; fromAnchor: string; x1: number; y1: number; x2: number; y2: number }
const connectDrag = ref<ConnectDrag | null>(null)
const pendingEdge = ref<{ from: string; fromAnchor: string; to: string; toAnchor: string } | null>(null)

function cancelConnectDrag() {
  connectDrag.value = null
  window.removeEventListener('mousemove', onConnectDragMove)
  window.removeEventListener('mouseup', onConnectDragEnd)
}
function startAnchorDrag(e: MouseEvent, node: OntologyNode, anchorId: string) {
  e.stopPropagation()
  selectedNodeId.value = node.id
  selectedEdgeId.value = ''
  const p = anchorPoint(node, anchorId)
  connectDrag.value = {
    fromNodeId: node.id,
    fromAnchor: anchorId,
    x1: p.x,
    y1: p.y,
    x2: p.x,
    y2: p.y,
  }
  window.addEventListener('mousemove', onConnectDragMove)
  window.addEventListener('mouseup', onConnectDragEnd)
}
function onConnectDragMove(e: MouseEvent) {
  if (!connectDrag.value || !canvasEl.value) return
  const rect = canvasEl.value.getBoundingClientRect()
  connectDrag.value.x2 = (e.clientX - rect.left - pan.x) / zoom.value
  connectDrag.value.y2 = (e.clientY - rect.top - pan.y) / zoom.value
}
function onConnectDragEnd(e: MouseEvent) {
  const drag = connectDrag.value
  cancelConnectDrag()
  if (!drag) return
  const el = document.elementFromPoint(e.clientX, e.clientY) as HTMLElement | null
  const anchorEl = el?.closest('.node-anchor') as HTMLElement | null
  if (!anchorEl) {
    ElMessage.info('请将连线拖到另一个对象的连接锚点上')
    return
  }
  const toNodeId = anchorEl.dataset.nodeId || ''
  const toAnchor = anchorEl.dataset.anchorId || ''
  if (!toNodeId || !toAnchor) return
  if (toNodeId === drag.fromNodeId) {
    ElMessage.info('请连接到另一个对象的锚点')
    return
  }
  openNewEdgeDialog(drag.fromNodeId, drag.fromAnchor, toNodeId, toAnchor)
}

// 曲线连线与交互调整
interface Point2D { x: number; y: number }
function anchorDirection(anchorId?: string): Point2D {
  switch (anchorId) {
    case 'l': return { x: -1, y: 0 }
    case 'r': return { x: 1, y: 0 }
    case 'tl':
    case 'tr': return { x: 0, y: -1 }
    case 'bl':
    case 'br': return { x: 0, y: 1 }
    default: return { x: 1, y: 0 }
  }
}
function edgeRelationKey(relationType?: string): 'business' | 'binding' | 'rule' | 'other' {
  if (relationType === 'binding' || relationType === 'rule' || relationType === 'business') return relationType
  return 'other'
}
function edgeMarkerUrl(relationType?: string): string {
  return `url(#onto-arrow-${edgeRelationKey(relationType)})`
}
function edgeCurveShape(x1: number, y1: number, x2: number, y2: number, fromAnchor?: string, toAnchor?: string, offsetX = 0, offsetY = 0) {
  const ds = anchorDirection(fromAnchor)
  let de: Point2D
  if (toAnchor) {
    de = anchorDirection(toAnchor)
  } else {
    const dx = x2 - x1
    const dy = y2 - y1
    if (Math.abs(dx) < 1 && Math.abs(dy) < 1) {
      de = { x: -ds.x, y: -ds.y }
    } else if (Math.abs(dx) >= Math.abs(dy)) {
      de = { x: dx >= 0 ? -1 : 1, y: 0 }
    } else {
      de = { x: 0, y: dy >= 0 ? -1 : 1 }
    }
  }
  const dist = Math.hypot(x2 - x1, y2 - y1)
  const handle = Math.max(36, Math.min(240, dist * 0.42))
  const bendScale = 4 / 3
  const c1x = x1 + ds.x * handle + offsetX * bendScale
  const c1y = y1 + ds.y * handle + offsetY * bendScale
  const c2x = x2 + de.x * handle + offsetX * bendScale
  const c2y = y2 + de.y * handle + offsetY * bendScale
  const labelX = (x1 + 3 * c1x + 3 * c2x + x2) / 8
  const labelY = (y1 + 3 * c1y + 3 * c2y + y2) / 8
  const path = `M ${Math.round(x1)} ${Math.round(y1)} C ${Math.round(c1x)} ${Math.round(c1y)}, ${Math.round(c2x)} ${Math.round(c2y)}, ${Math.round(x2)} ${Math.round(y2)}`
  return { path, labelX, labelY }
}

const connectDragPath = computed(() => {
  const drag = connectDrag.value
  if (!drag) return ''
  return edgeCurveShape(drag.x1, drag.y1, drag.x2, drag.y2, drag.fromAnchor).path
})

const renderedEdges = computed(() => {
  return graph.value.edges
    .map((edge) => {
      const from = graph.value.nodes.find((n) => n.id === edge.from)
      const to = graph.value.nodes.find((n) => n.id === edge.to)
      if (!from || !to) return null
      const p1 = anchorPoint(from, edge.fromAnchor)
      const p2 = anchorPoint(to, edge.toAnchor)
      const shape = edgeCurveShape(p1.x, p1.y, p2.x, p2.y, edge.fromAnchor, edge.toAnchor, edge.offsetX || 0, edge.offsetY || 0)
      const relationKey = edgeRelationKey(edge.relationType)
      return {
        edge,
        path: shape.path,
        labelX: shape.labelX,
        labelY: shape.labelY,
        label: edge.label || '',
        relationKey,
        markerUrl: edgeMarkerUrl(edge.relationType),
        p1,
        p2,
      }
    })
    .filter((item): item is NonNullable<typeof item> => !!item)
})

function clientToStage(clientX: number, clientY: number): Point2D {
  if (!canvasEl.value) return { x: clientX, y: clientY }
  const rect = canvasEl.value.getBoundingClientRect()
  return { x: (clientX - rect.left - pan.x) / zoom.value, y: (clientY - rect.top - pan.y) / zoom.value }
}

let edgeDragState: { edgeId: string; startX: number; startY: number; originOffsetX: number; originOffsetY: number } | null = null
let justDraggedEdge = false
function startEdgeDrag(e: MouseEvent, edge: OntologyEdge) {
  if (e.button !== 0) return
  e.preventDefault()
  selectedEdgeId.value = edge.id
  selectedNodeId.value = ''
  const start = clientToStage(e.clientX, e.clientY)
  edgeDragState = {
    edgeId: edge.id,
    startX: start.x,
    startY: start.y,
    originOffsetX: edge.offsetX || 0,
    originOffsetY: edge.offsetY || 0,
  }
  window.addEventListener('mousemove', onEdgeDragMove)
  window.addEventListener('mouseup', endEdgeDrag)
}
function onEdgeDragMove(e: MouseEvent) {
  if (!edgeDragState) return
  const edge = graph.value.edges.find((x) => x.id === edgeDragState?.edgeId)
  if (!edge) return
  const cur = clientToStage(e.clientX, e.clientY)
  edge.offsetX = Math.round(edgeDragState.originOffsetX + (cur.x - edgeDragState.startX))
  edge.offsetY = Math.round(edgeDragState.originOffsetY + (cur.y - edgeDragState.startY))
  justDraggedEdge = true
}
function endEdgeDrag() {
  edgeDragState = null
  window.removeEventListener('mousemove', onEdgeDragMove)
  window.removeEventListener('mouseup', endEdgeDrag)
  if (justDraggedEdge) setTimeout(() => { justDraggedEdge = false }, 0)
}
function cancelEdgeDrag() {
  window.removeEventListener('mousemove', onEdgeDragMove)
  window.removeEventListener('mouseup', endEdgeDrag)
  edgeDragState = null
}
function onEdgeClick(edge: OntologyEdge) {
  if (justDraggedEdge) return
  selectedEdgeId.value = edge.id
  selectedNodeId.value = ''
}

interface EdgeAnchorDrag { edgeId: string; side: 'from' | 'to'; nodeId: string; x: number; y: number }
const edgeAnchorDrag = ref<EdgeAnchorDrag | null>(null)
function startEdgeAnchorDrag(e: MouseEvent, edge: OntologyEdge, side: 'from' | 'to') {
  if (e.button !== 0) return
  e.preventDefault()
  selectedEdgeId.value = edge.id
  selectedNodeId.value = ''
  const p = clientToStage(e.clientX, e.clientY)
  edgeAnchorDrag.value = {
    edgeId: edge.id,
    side,
    nodeId: side === 'from' ? edge.from : edge.to,
    x: p.x,
    y: p.y,
  }
  window.addEventListener('mousemove', onEdgeAnchorDragMove)
  window.addEventListener('mouseup', onEdgeAnchorDragEnd)
}
function onEdgeAnchorDragMove(e: MouseEvent) {
  if (!edgeAnchorDrag.value) return
  const p = clientToStage(e.clientX, e.clientY)
  edgeAnchorDrag.value.x = p.x
  edgeAnchorDrag.value.y = p.y
}
function onEdgeAnchorDragEnd(e: MouseEvent) {
  const drag = edgeAnchorDrag.value
  window.removeEventListener('mousemove', onEdgeAnchorDragMove)
  window.removeEventListener('mouseup', onEdgeAnchorDragEnd)
  if (!drag) return
  const el = document.elementFromPoint(e.clientX, e.clientY) as HTMLElement | null
  const anchorEl = el?.closest('.node-anchor') as HTMLElement | null
  const edge = graph.value.edges.find((x) => x.id === drag.edgeId)
  if (anchorEl && edge) {
    const nodeId = anchorEl.dataset.nodeId || ''
    const anchorId = anchorEl.dataset.anchorId || ''
    if (nodeId === drag.nodeId && anchorId) {
      if (drag.side === 'from') edge.fromAnchor = anchorId
      else edge.toAnchor = anchorId
      ElMessage.success('连接锚点已调整')
    } else {
      ElMessage.info('只能调整到同一对象的其它锚点')
    }
  }
  edgeAnchorDrag.value = null
}
function cancelEdgeAnchorDrag() {
  window.removeEventListener('mousemove', onEdgeAnchorDragMove)
  window.removeEventListener('mouseup', onEdgeAnchorDragEnd)
  edgeAnchorDrag.value = null
}

const selectedEdgeHandles = computed(() => {
  if (!selectedEdgeId.value) return []
  const item = renderedEdges.value.find((e) => e.edge.id === selectedEdgeId.value)
  if (!item) return []
  return [
    { edge: item.edge, side: 'from' as const, x: item.p1.x, y: item.p1.y, relationKey: item.relationKey },
    { edge: item.edge, side: 'to' as const, x: item.p2.x, y: item.p2.y, relationKey: item.relationKey },
  ]
})
const edgeAnchorPreviewPath = computed(() => {
  const drag = edgeAnchorDrag.value
  if (!drag) return ''
  const item = renderedEdges.value.find((e) => e.edge.id === drag.edgeId)
  if (!item) return ''
  const fixed = drag.side === 'from' ? item.p2 : item.p1
  return `M ${Math.round(fixed.x)} ${Math.round(fixed.y)} L ${Math.round(drag.x)} ${Math.round(drag.y)}`
})

// 对象属性编辑
const nodeDialogVisible = ref(false)
const nodeDraft = reactive<{
  id: string
  kind: string
  name: string
  note: string
  fields: OntologyField[]
  entityCode: string
  synonymsText: string
  owner: string
  sensitivity: string
  actionKey: string
  riskLevel: string
  connectorId: string
  endpointName: string
  method: string
  path: string
  requiresApproval: boolean
  idempotencyKey: string
  auditFieldsText: string
  metricKey: string
  formula: string
  unit: string
  sourceEntities: string[]
  rulesText: string
  rulesReviewed: boolean
}>({
  id: '', kind: '', name: '', note: '', fields: [],
  entityCode: '', synonymsText: '', owner: '', sensitivity: '',
  actionKey: '', riskLevel: 'write', connectorId: '', endpointName: '', method: '', path: '',
  requiresApproval: true, idempotencyKey: '', auditFieldsText: '',
  metricKey: '', formula: '', unit: '', sourceEntities: [],
  rulesText: '', rulesReviewed: false,
})
const nodeSampleJson = ref('')
const nodeDialogTitle = computed(() => {
  const map: Record<string, string> = {
    entity: '业务实体属性与字段配置',
    action: 'API Action 配置（外部动作仅经 API）',
    metric: '指标口径配置',
    doc_section: '文档分片与规则标注',
  }
  return map[nodeDraft.kind] || '对象属性与字段配置'
})
const entityNodes = computed(() => graph.value.nodes.filter((n) => n.kind === 'entity'))
const actionConnectors = computed(() => {
  const map = new Map<string, { id: string; name: string; orgName?: string }>()
  for (const r of resources.value.apis) {
    if (r.sourceId && !map.has(r.sourceId)) {
      map.set(r.sourceId, { id: r.sourceId, name: r.sourceName || r.sourceId, orgName: r.orgName })
    }
  }
  return Array.from(map.values())
})
const actionEndpoints = computed(() => {
  const cid = nodeDraft.connectorId
  if (!cid) return []
  return resources.value.apis
    .filter((r) => r.sourceId === cid)
    .map((r) => ({ name: r.name, method: r.method || 'GET', path: r.path || '/' }))
})
function onActionConnectorChange() {
  if (!actionEndpoints.value.some((e) => e.name === nodeDraft.endpointName)) {
    nodeDraft.endpointName = ''
    nodeDraft.method = ''
    nodeDraft.path = ''
  }
}
function onActionEndpointChange() {
  const ep = actionEndpoints.value.find((e) => e.name === nodeDraft.endpointName)
  if (ep) {
    nodeDraft.method = ep.method
    nodeDraft.path = ep.path
  }
}
function openNodeEditor(node: OntologyNode) {
  nodeDraft.id = node.id
  nodeDraft.kind = node.kind
  nodeDraft.name = node.name
  nodeDraft.note = node.note || ''
  nodeDraft.fields = (node.fields || []).map((f, idx) => normalizeField(JSON.parse(JSON.stringify(f)) as OntologyField, idx))
  nodeDraft.entityCode = node.entityCode || ''
  nodeDraft.synonymsText = (node.synonyms || []).join(', ')
  nodeDraft.owner = node.owner || ''
  nodeDraft.sensitivity = node.sensitivity || ''
  nodeDraft.actionKey = node.actionKey || ''
  nodeDraft.riskLevel = node.riskLevel || 'write'
  nodeDraft.connectorId = node.sourceId || ''
  nodeDraft.endpointName = node.endpointName || (node.kind === 'action' ? node.name : '')
  nodeDraft.method = node.method || ''
  nodeDraft.path = node.path || ''
  nodeDraft.requiresApproval = node.requiresApproval !== false
  nodeDraft.idempotencyKey = node.idempotencyKey || ''
  nodeDraft.auditFieldsText = (node.auditFields || []).join(', ')
  nodeDraft.metricKey = node.metricKey || ''
  nodeDraft.formula = node.formula || ''
  nodeDraft.unit = node.unit || ''
  nodeDraft.sourceEntities = Array.isArray(node.sourceEntities) ? [...node.sourceEntities] : []
  nodeDraft.rulesText = node.rulesText || ''
  nodeDraft.rulesReviewed = !!node.rulesReviewed
  try {
    nodeSampleJson.value = node.sampleValues && Object.keys(node.sampleValues).length
      ? JSON.stringify(node.sampleValues, null, 2)
      : ''
  } catch {
    nodeSampleJson.value = ''
  }
  nodeDialogVisible.value = true
}
function addFieldDraft() {
  nodeDraft.fields.push(normalizeField({ name: `字段${nodeDraft.fields.length + 1}`, type: 'string' }, nodeDraft.fields.length))
}
function removeFieldDraft(index: number) {
  nodeDraft.fields.splice(index, 1)
}
function setFieldEnums(field: OntologyField, value: unknown) {
  field.enumValues = String(value ?? '').split(/[,，]/).map((s) => s.trim()).filter(Boolean)
}
function saveNodeEditor() {
  const node = graph.value.nodes.find((n) => n.id === nodeDraft.id)
  if (!node) { nodeDialogVisible.value = false; return }
  let samples: Record<string, string> = {}
  const text = nodeSampleJson.value.trim()
  if (text) {
    try {
      const parsed = JSON.parse(text) as unknown
      if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
        samples = Object.fromEntries(Object.entries(parsed as Record<string, unknown>).map(([k, v]) => [k, String(v)]))
      } else {
        ElMessage.warning('对象样例值需为 JSON 对象')
        return
      }
    } catch {
      ElMessage.warning('对象样例值不是合法 JSON')
      return
    }
  }
  node.name = nodeDraft.name.trim() || node.name
  node.note = nodeDraft.note.trim()
  node.fields = nodeDraft.fields.map((f, idx) => normalizeField(f, idx))
  node.sampleValues = samples
  if (node.kind === 'entity') {
    node.entityCode = nodeDraft.entityCode.trim()
    node.synonyms = nodeDraft.synonymsText.split(/[,，]/).map((x) => x.trim()).filter(Boolean)
    node.owner = nodeDraft.owner.trim()
    node.sensitivity = nodeDraft.sensitivity
  }
  if (node.kind === 'action') {
    node.actionKey = nodeDraft.actionKey.trim()
    node.riskLevel = nodeDraft.riskLevel
    node.sourceId = nodeDraft.connectorId
    const connector = actionConnectors.value.find((c) => c.id === nodeDraft.connectorId)
    node.sourceName = connector?.name || ''
    node.sourceKind = 'api'
    node.endpointName = nodeDraft.endpointName || node.name
    node.method = nodeDraft.method || node.method
    node.path = nodeDraft.path || node.path
    node.requiresApproval = nodeDraft.requiresApproval
    node.idempotencyKey = nodeDraft.idempotencyKey.trim()
    node.auditFields = nodeDraft.auditFieldsText.split(/[,，]/).map((x) => x.trim()).filter(Boolean)
  }
  if (node.kind === 'metric') {
    node.metricKey = nodeDraft.metricKey.trim()
    node.formula = nodeDraft.formula.trim()
    node.unit = nodeDraft.unit.trim()
    node.sourceEntities = [...nodeDraft.sourceEntities]
  }
  if (node.kind === 'doc_section') {
    node.rulesText = nodeDraft.rulesText.trim()
    node.rulesReviewed = nodeDraft.rulesReviewed
  }
  nodeDialogVisible.value = false
  void refreshGovernance()
}

// 关联线编辑
const edgeDialogVisible = ref(false)
const edgeForm = reactive({
  id: '',
  cardinality: '1:N',
  label: '',
  description: '',
  relationType: 'business',
  fromAnchor: 'r',
  toAnchor: 'l',
  fromField: '',
  toField: '',
  joinType: 'left',
  idAlignment: '',
})
const edgeSourceName = ref('')
const edgeTargetName = ref('')
function defaultRelationType(fromId: string, toId: string): string {
  const fromKind = graph.value.nodes.find((n) => n.id === fromId)?.kind || ''
  const toKind = graph.value.nodes.find((n) => n.id === toId)?.kind || ''
  const isResource = (k: string) => k.startsWith('db') || k.startsWith('api') || k === 'doc_section'
  if ((fromKind === 'entity' && isResource(toKind)) || (toKind === 'entity' && isResource(fromKind))) return 'binding'
  if (fromKind === 'doc_section' || toKind === 'doc_section') return 'rule'
  return 'business'
}
function openNewEdgeDialog(from: string, fromAnchor: string, to: string, toAnchor: string) {
  pendingEdge.value = { from, fromAnchor, to, toAnchor }
  edgeForm.id = ''
  edgeForm.cardinality = '1:N'
  edgeForm.label = ''
  edgeForm.description = ''
  edgeForm.relationType = defaultRelationType(from, to)
  edgeForm.fromAnchor = fromAnchor || 'r'
  edgeForm.toAnchor = toAnchor || 'l'
  edgeForm.fromField = ''
  edgeForm.toField = ''
  edgeForm.joinType = 'left'
  edgeForm.idAlignment = ''
  edgeSourceName.value = graph.value.nodes.find((n) => n.id === from)?.name || '起点'
  edgeTargetName.value = graph.value.nodes.find((n) => n.id === to)?.name || '终点'
  selectedEdgeId.value = ''
  edgeDialogVisible.value = true
}
function openEdgeEditor(edge: OntologyEdge) {
  pendingEdge.value = null
  edgeForm.id = edge.id
  edgeForm.cardinality = edge.cardinality || '1:N'
  edgeForm.label = edge.label || ''
  edgeForm.description = edge.description || ''
  edgeForm.relationType = edge.relationType || defaultRelationType(edge.from, edge.to)
  edgeForm.fromAnchor = edge.fromAnchor || 'r'
  edgeForm.toAnchor = edge.toAnchor || 'l'
  edgeForm.fromField = edge.fromField || ''
  edgeForm.toField = edge.toField || ''
  edgeForm.joinType = edge.joinType || 'left'
  edgeForm.idAlignment = edge.idAlignment || ''
  edgeSourceName.value = graph.value.nodes.find((n) => n.id === edge.from)?.name || '起点'
  edgeTargetName.value = graph.value.nodes.find((n) => n.id === edge.to)?.name || '终点'
  selectedEdgeId.value = edge.id
  edgeDialogVisible.value = true
}
function applyEdgeForm(edge: OntologyEdge) {
  edge.cardinality = edgeForm.cardinality
  edge.label = edgeForm.label.trim()
  edge.description = edgeForm.description.trim()
  edge.relationType = edgeForm.relationType
  edge.fromAnchor = edgeForm.fromAnchor || edge.fromAnchor || 'r'
  edge.toAnchor = edgeForm.toAnchor || edge.toAnchor || 'l'
  edge.fromField = edgeForm.fromField.trim()
  edge.toField = edgeForm.toField.trim()
  edge.joinType = edgeForm.joinType
  edge.idAlignment = edgeForm.idAlignment.trim()
}
function saveEdgeEditor() {
  if (edgeForm.id) {
    const edge = graph.value.edges.find((e) => e.id === edgeForm.id)
    if (edge) applyEdgeForm(edge)
  } else if (pendingEdge.value) {
    const edge: OntologyEdge = {
      id: `edge-${Date.now()}-${Math.floor(Math.random() * 1000)}`,
      from: pendingEdge.value.from,
      fromAnchor: pendingEdge.value.fromAnchor,
      to: pendingEdge.value.to,
      toAnchor: pendingEdge.value.toAnchor,
      cardinality: edgeForm.cardinality,
      label: edgeForm.label.trim(),
      description: edgeForm.description.trim(),
    }
    applyEdgeForm(edge)
    graph.value.edges.push(edge)
    selectedEdgeId.value = edge.id
  }
  pendingEdge.value = null
  edgeDialogVisible.value = false
  void refreshGovernance()
}
function removeEdge() {
  graph.value.edges = graph.value.edges.filter((e) => e.id !== edgeForm.id)
  if (selectedEdgeId.value === edgeForm.id) selectedEdgeId.value = ''
  pendingEdge.value = null
  edgeDialogVisible.value = false
}

async function saveGraph() {
  if (!current.value) return
  saving.value = true
  try {
    await ontologyApi.update(current.value.id, { graph: graph.value })
    current.value.nodeCount = graph.value.nodes.length
    current.value.edgeCount = graph.value.edges.length
    ElMessage.success('业务模型本体画布已保存')
    await refreshGovernance()
    await loadSummaries()
  } finally {
    saving.value = false
  }
}

// ------------------------------------------------------------------ 资源中心
const resources = ref<OntologyResourceCenter>({ databases: [], apis: [], documents: [] })
const resourcesLoading = ref(false)
const resourceTotal = computed(
  () => resources.value.databases.length + resources.value.apis.length + resources.value.documents.length
)
async function loadResources() {
  resourcesLoading.value = true
  try {
    resources.value = await ontologyApi.resources()
  } finally {
    resourcesLoading.value = false
  }
}
interface ResourceGroup { name: string; orgName?: string; items: OntologyResourceItem[] }
function groupResources(list: OntologyResourceItem[]): ResourceGroup[] {
  const map = new Map<string, ResourceGroup>()
  for (const item of list) {
    const key = `${item.sourceId || ''}|${item.sourceName || '未分组'}`
    if (!map.has(key)) map.set(key, { name: item.sourceName || '未分组', orgName: item.orgName, items: [] })
    map.get(key)!.items.push(item)
  }
  return Array.from(map.values())
}
const resourceKeyword = ref('')
function resourceMatches(res: OntologyResourceItem, kw: string): boolean {
  if (!kw) return true
  const haystack = [
    res.name,
    res.note,
    res.sourceName,
    res.orgName,
    res.kind,
    res.method,
    res.path,
    res.sql,
    res.preview,
    ...(res.fields || []).flatMap((f) => [f.name, f.type, f.note, f.sample]),
  ]
    .filter(Boolean)
    .join(' ')
    .toLowerCase()
  return haystack.includes(kw)
}
const filteredDatabases = computed(() => {
  const kw = resourceKeyword.value.trim().toLowerCase()
  return resources.value.databases.filter((r) => resourceMatches(r, kw))
})
const filteredApis = computed(() => {
  const kw = resourceKeyword.value.trim().toLowerCase()
  return resources.value.apis.filter((r) => resourceMatches(r, kw))
})
const filteredDocuments = computed(() => {
  const kw = resourceKeyword.value.trim().toLowerCase()
  return resources.value.documents.filter((r) => resourceMatches(r, kw))
})
const dbGroups = computed(() => groupResources(filteredDatabases.value))
const apiGroups = computed(() => groupResources(filteredApis.value))
const docGroups = computed(() => groupResources(filteredDocuments.value))

// 自定义查询视图（数据库资源内手动维护的只读 SQL 资源）
const customSqlDialogVisible = ref(false)
const customSqlSaving = ref(false)
const customSqlFormRef = ref<FormInstance>()
const customSqlTemplates = ref<DbTemplate[]>([])
const customSqlForm = reactive({
  templateId: '',
  sqlId: '',
  name: '',
  description: '',
  sql: '',
})
const customSqlRules: FormRules = {
  templateId: [{ required: true, message: '请选择数据库连接', trigger: 'change' }],
  name: [{ required: true, message: '请输入自定义查询视图名称', trigger: 'blur' }],
  sql: [
    { required: true, message: '请输入 SQL 语句', trigger: 'blur' },
    {
      validator: (_r, v, cb) => {
        const cleaned = String(v || '').trimStart()
          .replace(/^(--[^\n]*\n\s*|\/\*[\s\S]*?\*\/\s*)+/, '')
          .toUpperCase()
        if (!/^(SELECT|WITH|EXPLAIN)\b/.test(cleaned)) return cb(new Error('仅支持 SELECT / WITH / EXPLAIN 只读查询'))
        cb()
      },
      trigger: 'blur',
    },
  ],
}

async function loadCustomSqlTemplates() {
  try {
    customSqlTemplates.value = await dbTemplatesApi.list()
  } catch {
    customSqlTemplates.value = []
  }
}

// SQL 编辑器：表/视图结构、分页预览、语法检查、输入提示
const sqlTextarea = ref<HTMLTextAreaElement | null>(null)
const customSqlSchema = ref<OntologyDbSchemaTable[]>([])
const customSqlSchemaMessage = ref('')
const schemaLoading = ref(false)
const selectedTableOrView = ref('')
const selectedTableColumns = computed(
  () => customSqlSchema.value.find((t) => t.name === selectedTableOrView.value)?.columns || []
)
const sqlChecking = ref(false)
const sqlCheckResult = ref<{ ok: boolean; message: string } | null>(null)
const sqlSuggestions = ref<string[]>([])
const SQL_KEYWORDS = [
  'SELECT', 'DISTINCT', 'FROM', 'WHERE', 'JOIN', 'LEFT JOIN', 'INNER JOIN', 'RIGHT JOIN',
  'ON', 'AND', 'OR', 'GROUP BY', 'ORDER BY', 'HAVING', 'LIMIT', 'OFFSET', 'AS',
  'WITH', 'UNION ALL', 'COUNT(*)', 'SUM(', 'AVG(', 'MAX(', 'MIN(', 'BETWEEN', 'IN', 'LIKE',
]
const previewLoading = ref(false)
const previewMode = ref<'sql' | 'table'>('sql')
const previewResult = ref<OntologySqlPreviewResult | null>(null)
const previewError = ref('')
const previewTitle = ref('')
const previewPage = ref(1)
const previewSize = ref(10)
const previewRows = computed(() => previewResult.value?.rows || [])

function resetSqlEditorState() {
  customSqlSchema.value = []
  customSqlSchemaMessage.value = ''
  selectedTableOrView.value = ''
  sqlSuggestions.value = []
  sqlCheckResult.value = null
  previewResult.value = null
  previewError.value = ''
  previewTitle.value = ''
  previewPage.value = 1
}
async function loadCustomSqlSchema() {
  resetSqlEditorState()
  const templateId = customSqlForm.templateId
  if (!templateId) return
  schemaLoading.value = true
  try {
    const res = await ontologyApi.dbSchema(templateId)
    customSqlSchema.value = res.tables || []
    customSqlSchemaMessage.value = res.message || ''
  } catch (e) {
    customSqlSchemaMessage.value = String(e ?? '读取表/视图结构失败')
  } finally {
    schemaLoading.value = false
  }
}
function onCustomSqlTemplateChange() {
  void loadCustomSqlSchema()
}
function openCustomSqlDialog(res?: OntologyResourceItem) {
  customSqlForm.templateId = res?.sourceId || ''
  customSqlForm.sqlId = res?.customSqlId && !res.customSqlId.startsWith('legacy-') ? res.customSqlId : ''
  customSqlForm.name = res?.name || ''
  customSqlForm.description = res?.note || ''
  customSqlForm.sql = res?.sql || ''
  resetSqlEditorState()
  customSqlDialogVisible.value = true
  void loadCustomSqlTemplates()
  if (customSqlForm.templateId) void loadCustomSqlSchema()
}
function onSelectTableOrView() {
  previewResult.value = null
  previewError.value = ''
  previewTitle.value = ''
  refreshSqlSuggestions(false)
}

function insertSqlAtCursor(text: string, replaceWord = false) {
  const ta = sqlTextarea.value
  if (!ta) return
  const value = customSqlForm.sql || ''
  const pos = ta.selectionStart ?? value.length
  const endPos = ta.selectionEnd ?? pos
  const before = value.slice(0, pos)
  const after = value.slice(endPos)
  let start = pos
  if (replaceWord) {
    const m = /([A-Za-z_][A-Za-z0-9_]*)$/.exec(before)
    if (m) start = pos - m[1].length
  }
  const insert = text
  customSqlForm.sql = value.slice(0, start) + insert + after
  sqlSuggestions.value = []
  sqlCheckResult.value = null
  nextTick(() => {
    ta.focus()
    const p = start + insert.length
    ta.setSelectionRange(p, p)
  })
}
function insertTableSql() {
  if (!selectedTableOrView.value) return
  if (!customSqlForm.sql.trim()) {
    insertSqlAtCursor(`SELECT * FROM ${selectedTableOrView.value} LIMIT 100`)
  } else {
    insertSqlAtCursor(selectedTableOrView.value, true)
  }
}
function insertColumnSql(name: string) {
  insertSqlAtCursor(name, true)
}

function sqlLocalSyntaxError(sql: string): string | null {
  const text = sql.trim()
  if (!text) return '请输入 SQL 语句'
  const cleaned = text
    .replace(/--[^\n]*/g, '')
    .replace(/\/\*[\s\S]*?\*\//g, '')
  let paren = 0
  let quote: string | null = null
  for (let i = 0; i < cleaned.length; i++) {
    const ch = cleaned[i]
    if (quote) {
      if (ch === quote) {
        if (cleaned[i + 1] === quote) i++
        else quote = null
      }
      continue
    }
    if (ch === "'" || ch === '"' || ch === '`') { quote = ch; continue }
    if (ch === '(') paren++
    else if (ch === ')') {
      paren--
      if (paren < 0) return '括号未配对：出现多余的右括号'
    }
  }
  if (quote) return '引号未闭合'
  if (paren !== 0) return '括号未配对'
  const upper = cleaned.trimStart().toUpperCase()
  if (!/^(SELECT|WITH|EXPLAIN)\b/.test(upper)) return '仅支持 SELECT / WITH / EXPLAIN 只读查询'
  if (upper.startsWith('SELECT') && !/\bFROM\b/.test(upper)) return 'SELECT 语句缺少 FROM 子句'
  return null
}

function cursorSqlWord() {
  const ta = sqlTextarea.value
  if (!ta) return ''
  const pos = ta.selectionStart ?? 0
  const before = (customSqlForm.sql || '').slice(0, pos)
  const m = /([A-Za-z_][A-Za-z0-9_]*)$/.exec(before)
  return m ? m[1] : ''
}
function refreshSqlSuggestions(force: boolean) {
  const word = cursorSqlWord()
  const lower = word.toLowerCase()
  if (!word && !force) {
    sqlSuggestions.value = []
    return
  }
  const pool = Array.from(new Set([
    ...SQL_KEYWORDS,
    ...customSqlSchema.value.map((t) => t.name),
    ...selectedTableColumns.value.map((c) => c.name),
  ]))
  sqlSuggestions.value = pool
    .filter((item) => !word || (item.toLowerCase().startsWith(lower) && item.toLowerCase() !== lower))
    .slice(0, 12)
}
function applySqlSuggestion(suggestion: string) {
  const suffix = suggestion.endsWith('(') ? '' : ' '
  insertSqlAtCursor(suggestion + suffix, true)
}
function onSqlInput(e: Event) {
  customSqlForm.sql = (e.target as HTMLTextAreaElement).value
  sqlCheckResult.value = null
  refreshSqlSuggestions(false)
}
function onSqlKeydown(e: KeyboardEvent) {
  if (e.key === 'Tab' && sqlSuggestions.value.length) {
    e.preventDefault()
    applySqlSuggestion(sqlSuggestions.value[0])
    return
  }
  if (e.key === 'Escape') {
    sqlSuggestions.value = []
    return
  }
  if ((e.ctrlKey || e.metaKey) && e.code === 'Space') {
    e.preventDefault()
    refreshSqlSuggestions(true)
  }
}

async function checkSql() {
  const sql = customSqlForm.sql.trim()
  const localErr = sqlLocalSyntaxError(sql)
  if (localErr) {
    sqlCheckResult.value = { ok: false, message: localErr }
    return
  }
  sqlChecking.value = true
  sqlCheckResult.value = null
  try {
    const res = await ontologyApi.validateCustomSql({ templateId: customSqlForm.templateId, sql })
    if (res.valid === false) {
      sqlCheckResult.value = { ok: false, message: res.error || 'SQL 语法检查失败' }
    } else {
      const fieldCount = (res.fields || []).length
      sqlCheckResult.value = {
        ok: true,
        message: `${res.message || '语法检查通过'}${fieldCount ? '，已识别 ' + fieldCount + ' 个字段' : ''}${res.warning ? '（' + res.warning + '）' : ''}`,
      }
    }
  } catch (e) {
    sqlCheckResult.value = { ok: false, message: String(e ?? '语法检查失败') }
  } finally {
    sqlChecking.value = false
  }
}

async function runSqlPreview(page: number) {
  const sql = customSqlForm.sql.trim()
  const localErr = sqlLocalSyntaxError(sql)
  if (localErr) {
    previewError.value = localErr
    previewResult.value = null
    return
  }
  if (!customSqlForm.templateId) {
    previewError.value = '请先选择数据库连接'
    previewResult.value = null
    return
  }
  previewMode.value = 'sql'
  previewPage.value = page
  previewLoading.value = true
  previewError.value = ''
  previewTitle.value = 'SQL 执行结果预览'
  try {
    const res = await ontologyApi.previewCustomSql({
      templateId: customSqlForm.templateId,
      sql,
      page,
      size: previewSize.value,
    })
    previewResult.value = res
    if (res.success === false) previewError.value = res.error || 'SQL 执行失败'
  } catch (e) {
    previewResult.value = null
    previewError.value = String(e ?? 'SQL 执行失败')
  } finally {
    previewLoading.value = false
  }
}
async function runTablePreview(page: number) {
  if (!customSqlForm.templateId) {
    previewError.value = '请先选择数据库连接'
    return
  }
  if (!selectedTableOrView.value) {
    previewError.value = '请先选择表或视图'
    return
  }
  previewMode.value = 'table'
  previewPage.value = page
  previewLoading.value = true
  previewError.value = ''
  previewTitle.value = `表/视图数据预览：${selectedTableOrView.value}`
  try {
    const res = await ontologyApi.previewDbTable(customSqlForm.templateId, {
      table: selectedTableOrView.value,
      page,
      size: previewSize.value,
    })
    previewResult.value = res
    if (res.success === false) previewError.value = res.error || '读取表/视图数据失败'
  } catch (e) {
    previewResult.value = null
    previewError.value = String(e ?? '读取表/视图数据失败')
  } finally {
    previewLoading.value = false
  }
}
function onPreviewPageChange(page: number) {
  if (previewMode.value === 'sql') void runSqlPreview(page)
  else void runTablePreview(page)
}
async function saveCustomSql() {
  if (!customSqlFormRef.value) return
  await customSqlFormRef.value.validate()
  const localErr = sqlLocalSyntaxError(customSqlForm.sql)
  if (localErr) {
    ElMessage.warning(localErr)
    return
  }
  customSqlSaving.value = true
  try {
    const payload = {
      templateId: customSqlForm.templateId,
      name: customSqlForm.name.trim(),
      description: customSqlForm.description.trim(),
      sql: customSqlForm.sql.trim(),
    }
    const result = customSqlForm.sqlId
      ? await ontologyApi.updateCustomSql(customSqlForm.templateId, customSqlForm.sqlId, payload)
      : await ontologyApi.createCustomSql(payload)
    ElMessage.success((result as { message?: string } | undefined)?.message || '自定义查询视图已保存')
    customSqlDialogVisible.value = false
    await loadResources()
  } finally {
    customSqlSaving.value = false
  }
}
async function removeCustomSql(res: OntologyResourceItem) {
  if (!res.sourceId || !res.customSqlId) return
  await ElMessageBox.confirm(`确认删除自定义查询视图「${res.name}」？`, '删除自定义查询视图', {
    type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消',
  })
  await ontologyApi.deleteCustomSql(res.sourceId, res.customSqlId)
  ElMessage.success('已删除')
  await loadResources()
}

// ------------------------------------------------------------------ 治理中心 / 发布门禁 / 模板 / Action 审批 / 反馈
function formatTime(ts?: number | null): string {
  if (!ts) return '-'
  const d = new Date(ts)
  const p = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`
}
const governanceDrawerVisible = ref(false)
const governanceTab = ref('check')
const governanceLoading = ref(false)
const publishing = ref(false)
const govOverview = ref<OntologyGovernanceOverview | null>(null)
const pendingActionCount = ref(0)

async function refreshGovernance() {
  if (!current.value?.id) return
  governanceLoading.value = true
  try {
    const report = await ontologyApi.governance(current.value.id)
    current.value.governance = report
  } catch {
    // 保持原有治理信息
  } finally {
    governanceLoading.value = false
  }
}
async function loadGovernanceOverview() {
  try {
    const res = await ontologyApi.governanceOverview()
    govOverview.value = res
    pendingActionCount.value = res.pendingActionRequests || 0
  } catch {
    govOverview.value = null
  }
}
const nodeIssues = computed<Record<string, string>>(() => {
  const out: Record<string, string> = {}
  const todos = current.value?.governance?.todos || []
  for (const t of todos) {
    if (t.targetType === 'node' && t.targetId && !out[t.targetId]) out[t.targetId] = t.message
  }
  return out
})
const edgeIssues = computed<Record<string, string>>(() => {
  const out: Record<string, string> = {}
  const todos = current.value?.governance?.todos || []
  for (const t of todos) {
    if (t.targetType === 'edge' && t.targetId && !out[t.targetId]) out[t.targetId] = t.message
  }
  return out
})
const guideSteps = computed(() => {
  const checklist = current.value?.governance?.checklist || []
  const doneOf = (key: string) => !!checklist.find((c) => c.key === key)?.done
  const metrics = current.value?.governance?.metrics || {}
  return [
    { key: 'entity', label: '建立业务实体', done: doneOf('entity') && doneOf('identifier'), hint: '创建实体并设置主键/业务标识与语义' },
    { key: 'binding', label: '绑定 DB/API/文档来源', done: doneOf('binding'), hint: '用「资源绑定」连线关联来源' },
    { key: 'fields', label: '字段语义与映射', done: doneOf('field_semantic'), hint: '补充字段含义、同义词、来源字段与样例' },
    { key: 'relations', label: '配置关系连接条件', done: doneOf('relation'), hint: '业务关系填写 fromField / toField' },
    { key: 'docs', label: '标注文档规则与指标口径', done: doneOf('doc_rules') && (metrics.metricCount || 0) > 0, hint: '抽取规则并校对，定义指标计算公式' },
    { key: 'actions', label: '定义 API Action 与审批幂等', done: doneOf('action'), hint: '仅 API 执行，必须审批 + 幂等键 + 风险等级' },
    { key: 'publish', label: '通过发布门禁并发布', done: doneOf('gate') && current.value?.status === 'published', hint: '清零阻断项后发布版本快照' },
  ]
})
async function openGovernanceDrawer() {
  if (!current.value) return
  governanceDrawerVisible.value = true
  governanceTab.value = 'check'
  await Promise.all([refreshGovernance(), loadFeedback(), loadVersions(), loadGovernanceOverview()])
}
async function exportGovernanceReport() {
  if (!current.value) return
  try {
    const res = await ontologyApi.governanceReportMarkdown(current.value.id)
    const blob = new Blob([res.markdown || ''], { type: 'text/markdown;charset=utf-8' })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `业务模型本体-治理报告-${(current.value.name || 'ontology').replace(/[\\/:*?"<>|]/g, '_')}.md`
    a.click()
    URL.revokeObjectURL(url)
    ElMessage.success('治理报告已导出')
  } catch {
    // http 拦截器已提示
  }
}
async function publishCurrent() {
  if (!current.value) return
  publishing.value = true
  try {
    await ontologyApi.update(current.value.id, { graph: graph.value })
    const res = await ontologyApi.publish(current.value.id, { note: '' })
    ElMessage.success(res.message || '业务模型本体已发布')
    current.value.status = 'published'
    current.value.version = res.version
    current.value.publishedAt = res.publishedAt
    await Promise.all([refreshGovernance(), loadSummaries(), loadGovernanceOverview(), loadVersions()])
  } catch (e) {
    const data = (e as { response?: { data?: { blockers?: OntologyGovernanceIssue[]; message?: string } } }).response?.data
    if (data?.blockers?.length) {
      ElMessage.warning(`存在 ${data.blockers.length} 个发布阻断项，请先整改`)
      governanceDrawerVisible.value = true
      governanceTab.value = 'check'
      await Promise.all([refreshGovernance(), loadVersions()])
    }
  } finally {
    publishing.value = false
  }
}
function locateIssue(todo: OntologyGovernanceIssue) {
  if (todo.targetType === 'node' && todo.targetId) {
    const node = graph.value.nodes.find((n) => n.id === todo.targetId)
    if (node) {
      governanceDrawerVisible.value = false
      selectedNodeId.value = node.id
      selectedEdgeId.value = ''
      openNodeEditor(node)
    }
  } else if (todo.targetType === 'edge' && todo.targetId) {
    const edge = graph.value.edges.find((e) => e.id === todo.targetId)
    if (edge) {
      governanceDrawerVisible.value = false
      openEdgeEditor(edge)
    }
  }
}
function addStructuredNode(kind: 'entity' | 'action' | 'metric') {
  if (!current.value) return
  const count = graph.value.nodes.length
  const x = 100 + (count % 4) * 290
  const y = 90 + Math.floor(count / 4) * 220
  const stamp = `${Date.now()}-${Math.floor(Math.random() * 1000)}`
  let node: OntologyNode
  if (kind === 'entity') {
    node = {
      id: `node-${stamp}`, kind: 'entity', name: '新业务实体', note: '', entityCode: 'new_entity',
      synonyms: [], owner: current.value.owner || '', sensitivity: 'internal', x, y,
      fields: [normalizeField({ name: 'id', type: 'string', note: '业务标识', primaryKey: true }, 0)],
      sampleValues: {},
    }
  } else if (kind === 'action') {
    node = {
      id: `node-${stamp}`, kind: 'action', name: '新 API Action', note: '', actionKey: 'new_action',
      riskLevel: 'write', requiresApproval: true, idempotencyKey: '', endpointName: '', method: 'POST', path: '',
      sourceId: '', sourceName: '', sourceKind: 'api', auditFields: [], x, y, fields: [], sampleValues: {},
    }
  } else {
    node = {
      id: `node-${stamp}`, kind: 'metric', name: '新指标口径', note: '', metricKey: 'new_metric',
      formula: '', unit: '', sourceEntities: [], x, y, fields: [], sampleValues: {},
    }
  }
  graph.value.nodes.push(node)
  selectedNodeId.value = node.id
  selectedEdgeId.value = ''
  openNodeEditor(node)
}

// 反馈
const feedbackItems = ref<OntologyFeedbackItem[]>([])
const feedbackLoading = ref(false)
async function loadFeedback() {
  if (!current.value) return
  feedbackLoading.value = true
  try {
    const res = await ontologyApi.feedback({ ontologyId: current.value.id })
    feedbackItems.value = res.items || []
  } catch {
    feedbackItems.value = []
  } finally {
    feedbackLoading.value = false
  }
}
async function resolveFeedbackItem(fb: OntologyFeedbackItem) {
  try {
    const { value } = await ElMessageBox.prompt('请填写处理说明（可选）', '标记反馈已解决', {
      confirmButtonText: '确定', cancelButtonText: '取消', inputValue: '',
    })
    await ontologyApi.resolveFeedback(fb.id, value || '')
    ElMessage.success('反馈已解决')
    await Promise.all([loadFeedback(), loadGovernanceOverview()])
  } catch {
    // cancel
  }
}

// 版本与复核
const versions = ref<{ id: string; version: string; note?: string; publishedBy?: string; publishedAt?: number; active?: boolean; nodeCount?: number; edgeCount?: number }[]>([])
const versionsLoading = ref(false)
const rollingBackVersionId = ref('')
async function rollbackToVersion(v: { id: string; version: string }) {
  if (!current.value) return
  await ElMessageBox.confirm(
    `确认将版本 ${v.version} 设为当前生效版本？画布将切换为该版本快照内容，客户端 AI 读取的本体也将同步切换。`,
    '版本回退',
    { type: 'warning', confirmButtonText: '设为生效', cancelButtonText: '取消' }
  )
  rollingBackVersionId.value = v.id
  try {
    const res = await ontologyApi.rollbackVersion(current.value.id, v.id)
    ElMessage.success(res.message || '已回退版本')
    await loadDetail(current.value.id)
    await Promise.all([loadVersions(), loadSummaries(), loadGovernanceOverview()])
  } catch {
    // http 拦截器已提示
  } finally {
    rollingBackVersionId.value = ''
  }
}
async function loadVersions() {
  if (!current.value) return
  versionsLoading.value = true
  try {
    const res = await ontologyApi.versions(current.value.id)
    versions.value = res.items || []
  } catch {
    versions.value = []
  } finally {
    versionsLoading.value = false
  }
}
async function markReviewed() {
  if (!current.value) return
  try {
    const res = await ontologyApi.review(current.value.id)
    current.value.reviewedAt = res.reviewedAt
    ElMessage.success(res.message || '已确认复核')
  } catch {
    // ignore
  }
}

// 模板
const templateDialogVisible = ref(false)
const templates = ref<OntologyTemplateItem[]>([])
const selectedTemplateKey = ref('')
const templateCreating = ref(false)
const templateForm = reactive({ name: '', orgId: '', owner: '' })
async function openTemplateDialog() {
  templateDialogVisible.value = true
  selectedTemplateKey.value = ''
  templateForm.name = ''
  templateForm.orgId = current.value?.orgId || ''
  templateForm.owner = current.value?.owner || ''
  try {
    templates.value = (await ontologyApi.templates()).templates || []
  } catch {
    templates.value = []
  }
}
async function createFromTemplate() {
  if (!selectedTemplateKey.value) return
  templateCreating.value = true
  try {
    const res = await ontologyApi.createFromTemplate(selectedTemplateKey.value, {
      name: templateForm.name.trim() || undefined,
      orgId: templateForm.orgId || '',
      owner: templateForm.owner.trim() || undefined,
    })
    ElMessage.success(res.message || '已创建草稿')
    templateDialogVisible.value = false
    await loadSummaries()
    if (res.id) await loadDetail(res.id)
  } finally {
    templateCreating.value = false
  }
}

// Action 审批与审计
const actionDrawerVisible = ref(false)
const actionRequests = ref<OntologyActionRequest[]>([])
const actionLoading = ref(false)
const actionStatusFilter = ref('pending')
const actionExecutingId = ref('')
const actionStatusFilters = [
  { label: '待审批', value: 'pending' },
  { label: '已通过', value: 'approved' },
  { label: '已执行', value: 'executed' },
  { label: '失败', value: 'failed' },
  { label: '已拒绝', value: 'rejected' },
  { label: '全部', value: '' },
]
function actionStatusLabel(status?: string): string {
  const map: Record<string, string> = {
    pending: '待审批', approved: '已通过', rejected: '已拒绝', executed: '已执行', failed: '执行失败',
  }
  return map[status || ''] || status || '-'
}
function actionStatusType(status?: string) {
  if (status === 'executed') return 'success'
  if (status === 'pending') return 'warning'
  if (status === 'approved') return ''
  if (status === 'rejected' || status === 'failed') return 'danger'
  return 'info'
}
async function loadActionRequests() {
  actionLoading.value = true
  try {
    const res = await ontologyApi.actionRequests({
      status: actionStatusFilter.value || undefined,
      page: 1,
      size: 100,
    })
    actionRequests.value = res.items || []
  } catch {
    actionRequests.value = []
  } finally {
    actionLoading.value = false
  }
}
function openActionDrawer() {
  actionDrawerVisible.value = true
  actionStatusFilter.value = 'pending'
  void Promise.all([loadActionRequests(), loadGovernanceOverview()])
}
function changeActionStatusFilter(value: string) {
  actionStatusFilter.value = value
  void loadActionRequests()
}
async function approveActionRequest(req: OntologyActionRequest) {
  try {
    const { value } = await ElMessageBox.prompt('请输入审批意见（可选）', '审批通过 Action 请求', {
      confirmButtonText: '通过', cancelButtonText: '取消', inputValue: '',
    })
    await ontologyApi.approveAction(req.id, value || '')
    ElMessage.success('已审批通过，申请人可执行')
    await Promise.all([loadActionRequests(), loadGovernanceOverview()])
  } catch {
    // cancel
  }
}
async function rejectActionRequest(req: OntologyActionRequest) {
  try {
    const { value } = await ElMessageBox.prompt('请填写拒绝原因（可选）', '拒绝 Action 请求', {
      confirmButtonText: '拒绝', cancelButtonText: '取消', inputValue: '',
    })
    await ontologyApi.rejectAction(req.id, value || '')
    ElMessage.success('已拒绝该 Action 请求')
    await Promise.all([loadActionRequests(), loadGovernanceOverview()])
  } catch {
    // cancel
  }
}
async function executeActionRequestItem(req: OntologyActionRequest) {
  try {
    await ElMessageBox.confirm(`确认通过外部 API 执行 Action「${req.actionName || req.actionKey}」？执行结果将写入审计日志。`, '执行确认', {
      type: 'warning', confirmButtonText: '经 API 执行', cancelButtonText: '取消',
    })
  } catch {
    return
  }
  actionExecutingId.value = req.id
  try {
    const res = await ontologyApi.executeAction(req.id)
    if (res.success) ElMessage.success(res.message || 'Action 已执行')
    else ElMessage.warning(res.message || 'Action 执行失败，已记录审计')
    await Promise.all([loadActionRequests(), loadGovernanceOverview()])
  } finally {
    actionExecutingId.value = ''
  }
}
const auditDialogVisible = ref(false)
const auditLoading = ref(false)
const auditItems = ref<OntologyActionAudit[]>([])
const auditRequestId = ref('')
const auditActionTitle = ref('')
async function loadAudit() {
  if (!auditRequestId.value) return
  auditLoading.value = true
  try {
    const res = await ontologyApi.actionRequestAudit(auditRequestId.value)
    auditItems.value = res.items || []
  } catch {
    auditItems.value = []
  } finally {
    auditLoading.value = false
  }
}
function reloadAudit() {
  void loadAudit()
}
function openAuditDialog(req: OntologyActionRequest) {
  auditRequestId.value = req.id
  auditActionTitle.value = `${req.actionName || req.actionKey} · ${req.id}`
  auditDialogVisible.value = true
  auditItems.value = []
  void loadAudit()
}

onMounted(async () => {
  window.addEventListener('keydown', handleMaxKeydown)
  document.addEventListener('mousedown', handleOutsideMouseDown)
  await Promise.all([loadOrgs(), loadSummaries(), loadResources(), loadGovernanceOverview()])
  if (summaries.value.length && !current.value) {
    await loadDetail(summaries.value[0].id)
  }
})
onBeforeUnmount(() => {
  window.removeEventListener('keydown', handleMaxKeydown)
  document.removeEventListener('mousedown', handleOutsideMouseDown)
  endNodeDrag()
  endCanvasPan()
  cancelConnectDrag()
  cancelEdgeDrag()
  cancelEdgeAnchorDrag()
})
</script>

<style scoped>
.ontology-page { display: flex; flex-direction: column; min-height: 0; height: 100%; }
.ontology-page.maximized {
  position: fixed;
  inset: 0;
  z-index: 1800;
  padding: 12px;
  background: var(--bg-app);
  height: 100vh;
}
.resource-drawer-panel {
  position: fixed;
  right: 0;
  top: 0;
  bottom: 0;
  width: 380px;
  max-width: 92vw;
  z-index: 3000;
  background: var(--bg-card);
  border-left: 1px solid var(--border-default);
  box-shadow: -10px 0 30px rgba(15, 40, 25, 0.16);
  display: flex;
  flex-direction: column;
}
.resource-drawer-enter-active,
.resource-drawer-leave-active { transition: transform .2s ease, opacity .2s ease; }
.resource-drawer-enter-from,
.resource-drawer-leave-to { transform: translateX(100%); opacity: 0.5; }
.header-actions { display: flex; align-items: center; gap: 8px; flex-shrink: 0; }
.ontology-tabs { flex: 1; min-height: 0; display: flex; flex-direction: column; }
.ontology-tabs :deep(.el-tabs__header) { margin-bottom: 8px; flex-shrink: 0; }
.ontology-tabs :deep(.el-tabs__content) { flex: 1; min-height: 0; overflow: hidden; }
.ontology-tabs :deep(.el-tab-pane) { height: 100%; min-height: 0; overflow: hidden; }
.ontology-workspace {
  display: flex;
  gap: 10px;
  height: 100%;
  min-height: 0;
  align-items: stretch;
}
.ontology-workspace .page-card,
.ontology-workspace .page-card + .page-card { margin-top: 0 !important; }
.ontology-list-panel { width: 250px; flex-shrink: 0; display: flex; flex-direction: column; min-height: 0; height: 100%; padding: 12px; }
.ontology-list-rail { width: 42px; flex-shrink: 0; display: flex; flex-direction: column; align-items: center; gap: 8px; min-height: 0; height: 100%; padding: 10px 4px; }
.ontology-list-rail .rail-title { writing-mode: vertical-rl; letter-spacing: 2px; font-size: 12px; font-weight: 600; color: var(--text-secondary); user-select: none; }
.ontology-canvas-panel { flex: 1; min-width: 0; display: flex; flex-direction: column; padding: 12px; min-height: 0; height: 100%; }
.panel-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; margin-bottom: 10px; flex-shrink: 0; min-height: 36px; }
.canvas-toolbar { min-height: 36px; }
.panel-title { font-size: 14px; font-weight: 600; color: var(--text-primary); white-space: nowrap; }
.panel-sub { font-size: 10.5px; color: var(--text-secondary); margin-top: 2px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.panel-head > div:first-child { min-width: 0; flex: 1; }
.list-search { margin-bottom: 8px; flex-shrink: 0; }
.ontology-card-list { flex: 1; min-height: 0; overflow-y: auto; padding-right: 2px; }
.ontology-card {
  border: 1px solid var(--border-default);
  border-radius: 10px;
  padding: 10px;
  margin-bottom: 8px;
  cursor: pointer;
  background: var(--bg-card);
  transition: border-color .15s, background-color .15s;
}
.ontology-card:hover { border-color: var(--brand-primary); background: rgba(7, 193, 96, 0.04); }
.ontology-card.active { border-color: var(--brand-primary); background: rgba(7, 193, 96, 0.08); }
.ontology-card-head { display: flex; align-items: center; justify-content: space-between; gap: 6px; }
.ontology-card-name { font-size: 13px; font-weight: 600; color: var(--text-primary); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.ontology-card-desc { font-size: 12px; color: var(--text-secondary); margin-top: 5px; line-height: 1.5; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
.ontology-card-meta { display: flex; justify-content: space-between; gap: 6px; font-size: 11px; color: var(--text-tertiary); margin-top: 7px; }
.ontology-card-actions { display: flex; justify-content: flex-end; gap: 4px; margin-top: 4px; }
.list-pagination { flex-shrink: 0; display: flex; justify-content: center; padding-top: 8px; }

.canvas-toolbar { display: flex; align-items: center; justify-content: space-between; gap: 8px; flex-wrap: wrap; flex-shrink: 0; }
.canvas-title { display: flex; align-items: center; gap: 8px; font-size: 14px; font-weight: 600; color: var(--text-primary); min-width: 0; }
.semantic-tag { flex-shrink: 0; }
.canvas-tools { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
.zoom-tools { display: inline-flex; align-items: center; gap: 4px; margin: 0 4px; }
.zoom-value { font-size: 12px; color: var(--text-secondary); min-width: 36px; text-align: center; }
.canvas-hint { font-size: 11px; color: var(--text-secondary); margin: 8px 0; line-height: 1.5; flex-shrink: 0; }
.ontology-canvas {
  position: relative;
  flex: 1;
  min-height: 0;
  overflow: hidden;
  border: 1px dashed var(--border-strong);
  border-radius: 10px;
  background-color: #fafcfa;
  background-image: radial-gradient(rgba(7, 193, 96, 0.13) 1px, transparent 1px);
  background-size: 18px 18px;
  cursor: grab;
}
.ontology-canvas.connecting { cursor: crosshair; border-color: var(--warning); }
.ontology-canvas:active { cursor: grabbing; }
.canvas-empty { height: 100%; display: flex; align-items: center; justify-content: center; }
.canvas-stage { position: absolute; left: 0; top: 0; width: 4000px; height: 3000px; transform-origin: 0 0; overflow: visible; }
.edge-layer { position: absolute; left: 0; top: 0; overflow: visible; pointer-events: none; }
.edge-group { pointer-events: all; cursor: pointer; }
.edge-hit { fill: none; stroke: transparent; stroke-width: 16; pointer-events: stroke; stroke-linejoin: round; stroke-linecap: round; cursor: move; }
.edge-line { fill: none; stroke: #3b6fb6; stroke-width: 1.9; pointer-events: none; stroke-linejoin: round; stroke-linecap: round; }
.edge-group.rel-business .edge-line { stroke: #3b6fb6; }
.edge-group.rel-binding .edge-line { stroke: #07C160; }
.edge-group.rel-rule .edge-line { stroke: #e08a00; }
.edge-group.rel-other .edge-line { stroke: #8e8e93; }
.edge-group.active .edge-line { stroke-width: 2.8; filter: drop-shadow(0 0 3px rgba(7, 193, 96, 0.45)); }
.edge-label-bg { fill: #fff; stroke: #cfd8e3; pointer-events: none; }
.edge-group.rel-business .edge-label-bg { stroke: #9db4d6; }
.edge-group.rel-binding .edge-label-bg { stroke: #8ddcb0; }
.edge-group.rel-rule .edge-label-bg { stroke: #ecc58a; }
.edge-group.rel-other .edge-label-bg { stroke: #c7c7cc; }
.edge-group.active .edge-label-bg { stroke-width: 1.6; }
.edge-label { font-size: 11px; fill: #3b4d63; pointer-events: none; user-select: none; }
.edge-group.rel-binding .edge-label { fill: #0b7a43; }
.edge-group.rel-rule .edge-label { fill: #9a5b00; }
.edge-group.rel-business .edge-label { fill: #2f568f; }
.edge-temp { stroke: #FF9F0A; stroke-width: 2; pointer-events: none; }
.edge-endpoint-handle {
  position: absolute;
  width: 16px;
  height: 16px;
  margin-left: -8px;
  margin-top: -8px;
  border-radius: 50%;
  background: #fff;
  border: 3px solid #3b6fb6;
  box-sizing: border-box;
  z-index: 8;
  cursor: grab;
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.18);
  transition: transform .12s;
}
.edge-endpoint-handle:hover { transform: scale(1.25); }
.edge-endpoint-handle.rel-binding { border-color: #07C160; }
.edge-endpoint-handle.rel-rule { border-color: #e08a00; }
.edge-endpoint-handle.rel-other { border-color: #8e8e93; }
.edge-endpoint-handle.dragging { cursor: grabbing; opacity: 0.65; }
.canvas-edge-tip { font-size: 11px; color: var(--text-tertiary); margin-left: 8px; }
.ontology-node {
  position: absolute;
  width: 260px;
  height: 188px;
  box-sizing: border-box;
  overflow: visible;
  background: #fff;
  border: 1px solid #d8e0d8;
  border-radius: 10px;
  box-shadow: 0 3px 10px rgba(15, 40, 25, 0.08);
  padding: 8px;
  cursor: move;
  user-select: none;
  transition: box-shadow .15s, border-color .15s;
}
.ontology-node:hover { border-color: #07C160; box-shadow: 0 5px 16px rgba(7, 193, 96, 0.16); }
.ontology-node.active { border-color: #07C160; box-shadow: 0 0 0 2px rgba(7, 193, 96, 0.16); }
.node-anchor {
  position: absolute;
  width: 12px;
  height: 12px;
  margin-left: -6px;
  margin-top: -6px;
  border-radius: 50%;
  background: #fff;
  border: 2px solid #576B95;
  box-sizing: border-box;
  cursor: crosshair;
  z-index: 3;
  transition: transform .12s, background-color .12s, border-color .12s;
}
.node-anchor:hover { transform: scale(1.35); background: #07C160; border-color: #07C160; }
.edge-temp { stroke: #FF9F0A; stroke-width: 2; pointer-events: none; }
.node-head { display: flex; align-items: center; gap: 6px; min-width: 0; }
.node-kind { flex-shrink: 0; font-size: 10px; padding: 1px 6px; border-radius: 4px; background: rgba(7, 193, 96, 0.12); color: #0b7a43; }
.node-kind.kind-db_view { background: rgba(87, 107, 149, 0.14); color: #3c5070; }
.node-kind.kind-db_sql { background: rgba(255, 159, 10, 0.16); color: #a66300; }
.node-kind.kind-api_endpoint { background: rgba(106, 90, 205, 0.14); color: #5947b0; }
.node-kind.kind-doc_section { background: rgba(7, 193, 96, 0.14); color: #0b7a43; }
.node-kind.kind-custom { background: rgba(142, 142, 147, 0.16); color: #5c5c60; }
.node-name { font-size: 13px; font-weight: 600; color: #191919; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; flex: 1; }
.node-note { font-size: 11px; color: #777; margin-top: 4px; line-height: 1.4; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
.node-fields { margin-top: 6px; border-top: 1px solid #f0f0f0; padding-top: 5px; display: flex; flex-direction: column; gap: 3px; max-height: 88px; overflow: hidden; }
.node-field { display: flex; justify-content: space-between; gap: 6px; font-size: 11px; color: #333; }
.node-field-name { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.node-field-type { color: #9a9a9a; flex-shrink: 0; }
.node-field-more { font-size: 10px; color: #9a9a9a; }
.node-actions { display: flex; justify-content: flex-end; gap: 8px; margin-top: 6px; }
.node-actions button { border: none; background: transparent; color: #576B95; font-size: 11px; padding: 0; cursor: pointer; }
.node-actions button:hover { text-decoration: underline; }
.node-actions button.danger { color: var(--danger); }
.resource-drawer-body { height: 100%; display: flex; flex-direction: column; min-height: 0; padding: 12px; }
.drawer-head-actions { display: flex; align-items: center; gap: 6px; flex-shrink: 0; }
.resource-search { margin-bottom: 6px; flex-shrink: 0; }
.resource-search :deep(.el-input__wrapper) { min-height: 28px; }
.resource-tab-cards { display: grid; grid-template-columns: repeat(3, 1fr); gap: 6px; flex-shrink: 0; margin-bottom: 6px; }
.resource-tab-card {
  height: 30px;
  border: 1px solid var(--border-default);
  background: #f8fbf9;
  border-radius: 8px;
  padding: 0 6px;
  cursor: pointer;
  display: flex;
  flex-direction: row;
  align-items: center;
  justify-content: center;
  gap: 5px;
  transition: border-color .15s, background-color .15s, color .15s;
}
.resource-tab-card:hover { border-color: var(--brand-primary); }
.resource-tab-card.active { border-color: var(--brand-primary); background: rgba(7, 193, 96, 0.10); color: #0b6b3a; }
.rt-icon { font-size: 15px; color: var(--text-secondary); }
.resource-tab-card.active .rt-icon { color: var(--brand-primary); }
.rt-count { font-size: 12px; font-weight: 600; color: var(--text-secondary); }
.resource-tab-card.active .rt-count { color: #0b6b3a; }
.resource-drawer-list { flex: 1; min-height: 0; overflow-y: auto; padding-right: 2px; }
.resource-list-head { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; margin-bottom: 8px; }
.resource-list-tip { font-size: 11px; color: var(--text-tertiary); line-height: 1.4; flex: 1; min-width: 120px; }
.resource-empty { font-size: 11px; color: var(--text-tertiary); padding: 14px 6px; line-height: 1.6; }
.resource-group { margin-bottom: 8px; border: 1px solid #edf1ee; border-radius: 8px; padding: 6px; }
.resource-group-name { font-size: 11px; color: #7a8a80; padding: 2px 4px 5px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.resource-item { display: flex; align-items: center; gap: 6px; padding: 5px 6px; border-radius: 6px; cursor: grab; font-size: 12px; }
.resource-item:hover { background: rgba(7, 193, 96, 0.08); }
.resource-item:active { cursor: grabbing; }
.resource-kind { flex-shrink: 0; font-size: 10px; padding: 1px 5px; border-radius: 4px; background: rgba(7, 193, 96, 0.12); color: #0b7a43; }
.resource-kind.kind-db_view { background: rgba(87, 107, 149, 0.14); color: #3c5070; }
.resource-kind.kind-db_sql { background: rgba(255, 159, 10, 0.16); color: #a66300; }
.resource-kind.kind-api { background: rgba(106, 90, 205, 0.14); color: #5947b0; }
.resource-kind.kind-doc { background: rgba(7, 193, 96, 0.14); color: #0b7a43; }
.resource-item-main { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 1px; }
.resource-name { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: #333; }
.resource-note { font-size: 10px; color: var(--text-tertiary); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; line-height: 1.3; }
.resource-item-actions { display: inline-flex; align-items: center; gap: 2px; flex-shrink: 0; }
.resource-item-actions button {
  border: none;
  background: transparent;
  color: #576B95;
  cursor: pointer;
  font-size: 12px;
  padding: 1px 3px;
  border-radius: 4px;
}
.resource-item-actions button:hover { background: rgba(0, 0, 0, 0.06); }
.resource-item-actions button.danger { color: var(--danger); }

.embedded-resource-view { height: 100%; min-height: 0; overflow: hidden; }
.embedded-resource-view :deep(.page) { height: 100%; min-height: 0; }

.sql-workbench { border: 1px solid var(--border-default); border-radius: 10px; padding: 10px; background: #fbfdfb; }
.sql-workbench-head { display: flex; justify-content: space-between; align-items: center; gap: 10px; flex-wrap: wrap; margin-bottom: 8px; }
.schema-picker, .sql-actions { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
.sql-label { font-size: 12px; font-weight: 600; color: var(--text-primary); }
.sql-editor-wrap { position: relative; }
.sql-textarea {
  width: 100%;
  min-height: 180px;
  resize: vertical;
  border: 1px solid var(--border-default);
  border-radius: 8px;
  padding: 10px 12px;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12.5px;
  line-height: 1.6;
  color: var(--text-primary);
  background: var(--bg-card);
  outline: none;
  box-sizing: border-box;
}
.sql-textarea:focus { border-color: var(--brand-primary); box-shadow: 0 0 0 2px rgba(7, 193, 96, 0.12); }
.sql-suggestions {
  position: absolute;
  left: 0;
  right: 0;
  top: 100%;
  margin-top: 4px;
  z-index: 5;
  background: var(--bg-card);
  border: 1px solid var(--border-default);
  border-radius: 8px;
  box-shadow: 0 6px 18px rgba(0, 0, 0, 0.12);
  padding: 6px;
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  align-items: center;
}
.sql-suggestions-tip { font-size: 10px; color: var(--text-tertiary); width: 100%; }
.sql-suggestions button {
  border: 1px solid var(--border-default);
  background: #f7faf8;
  border-radius: 5px;
  padding: 2px 7px;
  font-size: 11px;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  color: #315c45;
  cursor: pointer;
}
.sql-suggestions button:hover { border-color: var(--brand-primary); background: rgba(7, 193, 96, 0.1); }
.sql-check-result { margin-top: 6px; font-size: 12px; padding: 6px 9px; border-radius: 6px; line-height: 1.5; }
.sql-check-result.ok { color: #0b6b3a; background: rgba(7, 193, 96, 0.10); border: 1px solid rgba(7, 193, 96, 0.25); }
.sql-check-result.fail { color: #b42318; background: #fff2f0; border: 1px solid #ffccc7; }
.schema-columns-panel { border: 1px solid var(--border-default); border-radius: 8px; height: 180px; display: flex; flex-direction: column; background: var(--bg-card); overflow: hidden; }
.schema-columns-title { flex-shrink: 0; padding: 6px 8px; font-size: 12px; font-weight: 600; color: var(--text-primary); border-bottom: 1px solid var(--border-default); background: #f6faf7; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.schema-column-list { flex: 1; min-height: 0; overflow-y: auto; padding: 4px; display: flex; flex-direction: column; gap: 2px; }
.schema-column-item { display: flex; align-items: center; justify-content: space-between; gap: 6px; border: none; background: transparent; border-radius: 5px; padding: 3px 5px; cursor: pointer; text-align: left; font-size: 11px; }
.schema-column-item:hover { background: rgba(7, 193, 96, 0.08); }
.col-name { color: #333; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.col-type { color: var(--text-tertiary); flex-shrink: 0; font-size: 10px; }
.schema-empty { font-size: 11px; color: var(--text-tertiary); padding: 8px; line-height: 1.5; }
.sql-preview-panel { margin-top: 10px; border: 1px solid var(--border-default); border-radius: 8px; padding: 8px; background: var(--bg-card); }
.sql-preview-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; margin-bottom: 6px; flex-wrap: wrap; }
.preview-meta { font-size: 11px; color: var(--text-secondary); }
.sql-preview-pagination { display: flex; justify-content: center; margin-top: 8px; }
.fields-editor-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; margin: 4px 0 8px; flex-wrap: wrap; }
.fields-editor-actions { display: flex; align-items: center; gap: 6px; }
.field-pull-head { margin-bottom: 8px; font-size: 12px; }
.field-pull-toolbar { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; margin: 4px 0 8px; }
.field-pull-preview { margin-top: 10px; }
.field-pull-preview .test-body { margin-top: 6px; }
.section-title-inline { font-size: 13px; font-weight: 600; color: var(--text-primary); }
.range-inputs { display: flex; align-items: center; gap: 4px; }
.range-inputs span { color: #999; flex-shrink: 0; }
.edge-direction { font-size: 13px; color: var(--text-primary); font-weight: 500; }
.field-hint { font-size: 11px; color: var(--text-secondary); line-height: 1.5; margin-top: 3px; }

/* ---------- 业务模型本体：治理/实体/审批扩展 ---------- */
.panel-head-actions { display: flex; align-items: center; gap: 6px; }
.gov-mini { font-size: 11px; font-weight: 600; }
.gov-mini.ok { color: #0b8a4a; }
.gov-mini.bad { color: #c45656; }
.canvas-add-actions { display: flex; align-items: center; gap: 4px; margin-top: 2px; }
.canvas-add-actions .el-button { padding: 0 4px; height: 20px; }
.canvas-help-tip { font-size: 11px; color: #8a6d3b; background: #fdf6ec; border: 1px solid #f3d19e; border-radius: 8px; padding: 1px 6px; cursor: help; }
.canvas-guide {
  position: absolute; left: 50%; top: 50%; transform: translate(-50%, -50%);
  width: min(560px, 86%); background: rgba(255,255,255,0.96); border: 1px solid #e4e7ed;
  border-radius: 14px; padding: 18px 22px; box-shadow: 0 8px 30px rgba(0,0,0,0.08); z-index: 5;
}
.canvas-guide-title { font-size: 15px; font-weight: 700; color: #191919; margin-bottom: 4px; }
.canvas-guide-desc { font-size: 12px; color: #888; margin-bottom: 10px; }
.canvas-guide-steps { margin: 0; padding: 0; list-style: none; }
.canvas-guide-steps li { display: flex; align-items: flex-start; gap: 8px; padding: 5px 0; font-size: 12.5px; color: #555; }
.canvas-guide-steps li .step-index {
  flex-shrink: 0; width: 18px; height: 18px; border-radius: 50%; background: #f0f2f5; color: #888;
  font-size: 11px; display: flex; align-items: center; justify-content: center; margin-top: 1px;
}
.canvas-guide-steps li.done .step-index { background: rgba(7,193,96,0.16); color: #07C160; }
.canvas-guide-steps li.done .step-text { color: #888; text-decoration: line-through; }
.canvas-guide-steps li em { font-style: normal; color: #999; font-weight: 400; }
.gov-guide { margin-bottom: 10px; }
.node-kind.kind-entity, .node-kind.kind-action, .node-kind.kind-metric { color: #fff; }
.node-kind.kind-entity { background: #2f7d5b; }
.node-kind.kind-action { background: #b25e09; }
.node-kind.kind-metric { background: #5b5bd6; }
.ontology-node.node-kind-entity { border-color: #2f7d5b; border-width: 1.5px; }
.ontology-node.node-kind-action { border-color: #b25e09; border-width: 1.5px; }
.ontology-node.node-kind-metric { border-color: #5b5bd6; border-width: 1.5px; }
.ontology-node.node-kind-db_table { border-color: #3b82f6; border-width: 1.5px; }
.ontology-node.node-kind-db_view { border-color: #0ea5e9; border-width: 1.5px; }
.ontology-node.node-kind-db_sql { border-color: #d97706; border-width: 1.5px; }
.ontology-node.node-kind-api_endpoint { border-color: #7c3aed; border-width: 1.5px; }
.ontology-node.node-kind-doc_section { border-color: #10b981; border-width: 1.5px; }
.ontology-node.node-kind-custom { border-color: #6b7280; border-width: 1.5px; }
.ontology-node.has-issue { box-shadow: 0 0 0 2px rgba(250,81,81,0.35); }
.node-issue-badge {
  flex-shrink: 0; width: 16px; height: 16px; border-radius: 50%; background: #fa5151; color: #fff;
  font-size: 11px; font-weight: 700; display: inline-flex; align-items: center; justify-content: center; cursor: help;
}
.edge-group.has-issue .edge-line { stroke: #fa5151; stroke-dasharray: 4 3; }
.edge-group.has-issue .edge-label-bg { fill: #fff1f0; stroke: #fa5151; }
.edge-field-row { display: flex; align-items: center; gap: 6px; width: 100%; }
.edge-field-row > span { color: #999; }
.gov-panel { display: flex; flex-direction: column; gap: 10px; }
.gov-score-card { display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; padding: 12px 14px; border: 1px solid #e4e7ed; border-radius: 12px; background: #fafbfc; }
.gov-score-main { display: flex; align-items: baseline; gap: 6px; }
.gov-score-num { font-size: 34px; font-weight: 800; color: #07C160; line-height: 1; }
.gov-score-sub { font-size: 12px; color: #888; }
.gov-score-meta { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
.gov-overview-strip { display: flex; gap: 16px; flex-wrap: wrap; font-size: 12px; color: #666; padding: 6px 4px; }
.gov-section-title { font-size: 13px; font-weight: 700; color: #333; margin: 10px 0 6px; display: flex; align-items: center; gap: 6px; }
.gov-checklist { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 6px; }
.gov-check-item { display: flex; gap: 8px; padding: 7px 9px; border: 1px solid #eef0f3; border-radius: 8px; background: #fff; }
.gov-check-item.done { border-color: rgba(7,193,96,0.35); background: rgba(7,193,96,0.04); }
.gov-check-mark { flex-shrink: 0; width: 18px; height: 18px; border-radius: 50%; background: #f0f2f5; color: #999; display: flex; align-items: center; justify-content: center; font-size: 11px; }
.gov-check-item.done .gov-check-mark { background: #07C160; color: #fff; }
.gov-check-label { font-size: 12.5px; font-weight: 600; color: #333; }
.gov-check-hint { font-size: 11px; color: #999; line-height: 1.5; margin-top: 1px; }
.gov-todo-list { display: flex; flex-direction: column; gap: 6px; }
.gov-todo { display: flex; align-items: center; justify-content: space-between; gap: 8px; padding: 8px 10px; border-radius: 8px; background: #fafafa; border: 1px solid #f0f0f0; font-size: 12.5px; }
.gov-todo.blocker { background: #fff6f6; border-color: #ffd6d6; }
.gov-todo-main { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
.gov-todo-target { color: #999; }
.gov-metrics-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 8px; margin-top: 12px; }
.gov-metric { background: #fafbfc; border: 1px solid #eef0f3; border-radius: 8px; padding: 8px 10px; display: flex; flex-direction: column; gap: 2px; }
.gov-metric span { font-size: 11px; color: #888; }
.gov-metric b { font-size: 16px; color: #191919; }
.gov-empty { padding: 20px 0; text-align: center; color: #999; font-size: 13px; }
.gov-section-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; font-size: 12px; color: #888; margin-bottom: 8px; }
.gov-feedback-item { border: 1px solid #eef0f3; border-radius: 8px; padding: 10px; margin-bottom: 8px; }
.gov-feedback-head { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; font-size: 12px; }
.gov-feedback-kind { font-weight: 600; color: #333; }
.gov-feedback-user { margin-left: auto; color: #999; }
.gov-feedback-content { margin-top: 6px; font-size: 13px; color: #444; line-height: 1.6; }
.gov-feedback-actions { margin-top: 8px; }
.gov-version-item { border-bottom: 1px solid #f0f0f0; padding: 9px 2px; font-size: 13px; }
.gov-version-main { display: flex; align-items: center; justify-content: space-between; gap: 10px; flex-wrap: wrap; }
.version-active-tag { margin-left: 6px; }
.gov-version-note { font-size: 12px; color: #888; margin-top: 4px; }
.node-preview-head, .node-api-test-head { display: flex; align-items: center; justify-content: space-between; gap: 10px; flex-wrap: wrap; margin-bottom: 8px; font-size: 12px; }
.node-preview-meta { margin-top: 8px; }
.test-result { margin-top: 4px; padding: 10px 12px; border-radius: 8px; border: 1px solid #e5e5e5; background: #fafafa; }
.test-result.ok { border-color: rgba(7,193,96,0.4); background: rgba(7,193,96,0.05); }
.test-result.fail { border-color: rgba(250,81,81,0.35); background: rgba(250,81,81,0.05); }
.test-line { font-size: 13px; font-weight: 600; margin-bottom: 4px; }
.test-result.ok .test-line { color: #059b4d; }
.test-result.fail .test-line { color: #d93f3f; }
.test-url { font-size: 11px; color: #888; word-break: break-all; margin-bottom: 6px; }
.test-body { margin: 0; max-height: 220px; overflow: auto; font-size: 12px; line-height: 1.55; background: #fff; border: 1px solid #eee; border-radius: 6px; padding: 8px; white-space: pre-wrap; word-break: break-all; }
.template-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; }
.template-card { border: 1px solid #e4e7ed; border-radius: 10px; padding: 12px; cursor: pointer; transition: all .15s; background: #fff; }
.template-card:hover { border-color: var(--brand-primary); }
.template-card.active { border-color: var(--brand-primary); background: rgba(7,193,96,0.06); box-shadow: 0 0 0 1px var(--brand-primary) inset; }
.template-name { font-size: 14px; font-weight: 700; color: #191919; }
.template-desc { font-size: 12px; color: #666; line-height: 1.5; margin-top: 6px; min-height: 36px; }
.template-meta { font-size: 11px; color: #999; margin-top: 6px; }
.action-panel { display: flex; flex-direction: column; gap: 8px; }
.action-toolbar { display: flex; align-items: center; justify-content: space-between; gap: 8px; flex-wrap: wrap; }
.action-status-filter { display: flex; gap: 4px; flex-wrap: wrap; }
.action-card { border: 1px solid #e4e7ed; border-radius: 10px; padding: 12px; margin-top: 8px; background: #fff; }
.action-card-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.action-name { font-size: 14px; font-weight: 700; color: #191919; }
.action-card-meta { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; font-size: 12px; color: #666; margin-top: 6px; }
.action-reason { font-size: 12.5px; color: #444; margin-top: 6px; }
.action-args { font-size: 12px; color: #555; margin-top: 4px; word-break: break-all; }
.action-args code { background: #f6f7f9; padding: 2px 5px; border-radius: 4px; font-family: ui-monospace, Menlo, Consolas, monospace; }
.action-note { font-size: 12px; color: #8a6d3b; margin-top: 4px; }
.action-error { font-size: 12px; color: #c45656; margin-top: 4px; }
.action-result { margin-top: 6px; font-size: 12px; }
.action-result pre { background: #f7f8fa; padding: 8px; border-radius: 6px; max-height: 200px; overflow: auto; white-space: pre-wrap; word-break: break-all; }
.action-card-actions { display: flex; align-items: center; justify-content: flex-end; gap: 6px; margin-top: 8px; }
.audit-head { display: flex; align-items: center; justify-content: space-between; margin-bottom: 8px; font-size: 13px; }
.audit-item { border-bottom: 1px solid #f0f0f0; padding: 8px 2px; }
.audit-detail { font-size: 12.5px; color: #444; margin-top: 4px; }
.audit-meta { font-size: 11px; color: #999; margin-top: 3px; }
</style>
