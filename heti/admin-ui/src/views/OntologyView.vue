<template>
  <div class="page page-fill ontology-page" :class="{ maximized }">
    <div class="page-header">
      <div>
        <h1 class="page-title">数据模型本体</h1>
        <p class="page-desc">统一维护数据模型本体及其数据库、API、文档资源；通过对象与字段语义、样例值和关联关系，帮助客户端理解数据深层关系并自动选择调用资源</p>
      </div>
      <div class="header-actions">
        <el-tooltip :content="maximized ? '恢复' : '最大化'" placement="bottom">
          <el-button size="small" circle :icon="maximized ? ScaleToOriginal : FullScreen" @click="toggleMaximized" />
        </el-tooltip>
      </div>
    </div>

    <el-tabs v-model="activeTab" class="ontology-tabs" @tab-change="onTabChange">
      <el-tab-pane label="模型本体" name="ontology">
        <div class="ontology-workspace">
          <!-- 左侧：模型本体卡片列表 -->
          <aside class="ontology-list-panel page-card">
            <div class="panel-head">
              <div>
                <div class="panel-title">模型本体</div>
                <div class="panel-sub">共 {{ listTotal }} 个</div>
              </div>
              <el-button size="small" type="primary" :icon="Plus" @click="openCreateOntology">新建</el-button>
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
                <div class="ontology-card-actions" @click.stop>
                  <el-button link type="primary" size="small" @click="openEditOntology(row)">编辑</el-button>
                  <el-button link type="danger" size="small" @click="removeOntology(row)">删除</el-button>
                </div>
              </div>
              <el-empty v-if="!listLoading && summaries.length === 0" description="暂无模型本体" :image-size="56" />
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

          <!-- 中间：可视化编辑画布 -->
          <section class="ontology-canvas-panel page-card" v-loading="detailLoading">
            <div class="canvas-toolbar">
              <div class="canvas-title">
                <span>{{ current?.name || '未选择模型本体' }}</span>
                <el-tag v-if="current?.semanticDescription" size="small" effect="plain" type="success" class="semantic-tag" :title="current.semanticDescription">
                  已配置语义
                </el-tag>
              </div>
              <div class="canvas-tools">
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
                <el-button size="small" type="primary" :loading="saving" :disabled="!current" @click="saveGraph">保存模型本体</el-button>
              </div>
            </div>
            <div class="canvas-hint">
              <span>打开「资源中心」抽屉，将资源拖拽到画布中；对象边缘默认有 6 个连接锚点，从一个对象的锚点拖到另一个对象的锚点即可创建关联并配置关系属性；双击对象编辑字段与样例值；滚轮缩放，空白处拖动平移。</span>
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
                <el-empty description="请在左侧选择或新建一个模型本体" :image-size="80" />
              </div>
              <div
                v-else
                class="canvas-stage"
                :style="{ transform: `translate(${pan.x}px, ${pan.y}px) scale(${zoom})` }"
              >
                <svg class="edge-layer" width="4000" height="3000">
                  <defs>
                    <marker id="onto-arrow" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse">
                      <path d="M 0 0 L 10 5 L 0 10 z" fill="#576B95" />
                    </marker>
                  </defs>
                  <line
                    v-if="connectDrag"
                    :x1="connectDrag.x1"
                    :y1="connectDrag.y1"
                    :x2="connectDrag.x2"
                    :y2="connectDrag.y2"
                    class="edge-line edge-temp"
                    stroke-dasharray="6 4"
                  />
                  <g
                    v-for="item in renderedEdges"
                    :key="item.edge.id"
                    class="edge-group"
                    :class="{ active: selectedEdgeId === item.edge.id }"
                    @mousedown.stop
                    @click.stop="openEdgeEditor(item.edge)"
                  >
                    <line :x1="item.x1" :y1="item.y1" :x2="item.x2" :y2="item.y2" class="edge-hit" />
                    <line :x1="item.x1" :y1="item.y1" :x2="item.x2" :y2="item.y2" class="edge-line" marker-end="url(#onto-arrow)" />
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
                  :class="{ active: selectedNodeId === node.id }"
                  :style="{ left: node.x + 'px', top: node.y + 'px' }"
                  @mousedown.stop="startNodeDrag($event, node)"
                  @click.stop="onNodeClick(node)"
                  @dblclick.stop="openNodeEditor(node)"
                >
                  <div class="node-head">
                    <span class="node-kind" :class="'kind-' + (node.kind || 'custom')">{{ kindLabel(node.kind) }}</span>
                    <span class="node-name" :title="node.name">{{ node.name }}</span>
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
              </div>
            </div>
          </section>

        </div>

        <!-- 右侧资源中心抽屉：仅模型本体使用，三张资源选项卡切换 -->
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

    <!-- 模型本体新建/编辑 -->
    <el-dialog v-model="ontologyDialogVisible" :title="editingOntologyId ? '编辑模型本体' : '新建模型本体'" width="560px" :close-on-click-modal="false">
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
            placeholder="不选择表示公共模型本体"
            style="width: 100%"
          />
          <div class="field-hint">{{ auth.isSuper ? '公共模型本体全站用户可见；选择组织后仅该组织及下级组织用户可见' : '普通管理员需选择自己管理的组织节点' }}</div>
        </el-form-item>
        <el-form-item label="用途说明">
          <el-input v-model="ontologyForm.description" type="textarea" :rows="2" maxlength="500" placeholder="描述该模型本体的业务范围与使用场景" />
        </el-form-item>
        <el-form-item label="语义描述">
          <el-input v-model="ontologyForm.semanticDescription" type="textarea" :rows="4" maxlength="2000" placeholder="供客户端大模型理解数据资源深层关系与选择调用范围的语义描述" />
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
    <el-dialog v-model="nodeDialogVisible" title="对象属性与字段配置" width="1040px" :close-on-click-modal="false">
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
        <el-form-item label="语义备注">
          <el-input v-model="nodeDraft.note" type="textarea" :rows="2" maxlength="1000" placeholder="描述该对象业务含义、用途与注意事项" />
        </el-form-item>
        <el-form-item label="对象样例值">
          <el-input v-model="nodeSampleJson" type="textarea" :rows="2" class="mono-input" placeholder='可选，JSON 对象，例如 {"customer_id":"C001","name":"张三"}' />
        </el-form-item>
      </el-form>
      <div class="fields-editor-head">
        <span class="section-title-inline">字段配置（{{ nodeDraft.fields.length }}）</span>
        <el-button size="small" :icon="Plus" @click="addFieldDraft">添加字段</el-button>
      </div>
      <el-table :data="nodeDraft.fields" size="small" border max-height="360" style="width: 100%">
        <el-table-column label="字段名" min-width="120">
          <template #default="{ row }"><el-input v-model="row.name" size="small" /></template>
        </el-table-column>
        <el-table-column label="类型/属性" width="120">
          <template #default="{ row }"><el-input v-model="row.type" size="small" placeholder="varchar / number" /></template>
        </el-table-column>
        <el-table-column label="备注" min-width="140">
          <template #default="{ row }"><el-input v-model="row.note" size="small" /></template>
        </el-table-column>
        <el-table-column label="主键/必填" width="92" align="center">
          <template #default="{ row }"><el-checkbox v-model="row.primaryKey">主键</el-checkbox></template>
        </el-table-column>
        <el-table-column label="可空" width="68" align="center">
          <template #default="{ row }"><el-checkbox v-model="row.nullable">可空</el-checkbox></template>
        </el-table-column>
        <el-table-column label="样例值" min-width="120">
          <template #default="{ row }"><el-input v-model="row.sample" size="small" /></template>
        </el-table-column>
        <el-table-column label="填值规则约束" min-width="150">
          <template #default="{ row }"><el-input v-model="row.rules" size="small" placeholder="如：非空 / 正则 / 只读" /></template>
        </el-table-column>
        <el-table-column label="枚举值（逗号分隔）" min-width="140">
          <template #default="{ row }">
            <el-input :model-value="(row.enumValues || []).join(',')" size="small" @update:model-value="setFieldEnums(row, $event)" />
          </template>
        </el-table-column>
        <el-table-column label="值范围" width="150">
          <template #default="{ row }">
            <div class="range-inputs">
              <el-input v-model="row.min" size="small" placeholder="最小" />
              <span>~</span>
              <el-input v-model="row.max" size="small" placeholder="最大" />
            </div>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="60" fixed="right">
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

    <!-- 关联线编辑 -->
    <el-dialog v-model="edgeDialogVisible" title="关联关系配置" width="480px" :close-on-click-modal="false">
      <el-form label-width="96px" size="small">
        <el-form-item label="关联方向">
          <span class="edge-direction">{{ edgeSourceName }} → {{ edgeTargetName }}</span>
        </el-form-item>
        <el-form-item label="关联基数">
          <el-select v-model="edgeForm.cardinality" style="width: 100%">
            <el-option label="1:1（一对一）" value="1:1" />
            <el-option label="1:N（一对多）" value="1:N" />
            <el-option label="N:N（多对多）" value="N:N" />
          </el-select>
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
          <el-input v-model="customSqlForm.description" type="textarea" :rows="2" maxlength="500" placeholder="说明该查询视图的业务含义、口径与适用范围，供模型本体和 AI 理解" />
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
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { Close, Coin, Connection, FolderOpened, FullScreen, Plus, Refresh, ScaleToOriginal, Search } from '@element-plus/icons-vue'
import { dbTemplatesApi, ontologyApi, orgsApi } from '@/api'
import type {
  DbTemplate,
  OntologyDbSchemaTable,
  OntologyDetail,
  OntologyEdge,
  OntologyField,
  OntologyGraph,
  OntologyNode,
  OntologyResourceCenter,
  OntologyResourceItem,
  OntologySqlPreviewResult,
  OntologySummary,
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

// ------------------------------------------------------------------ 模型本体列表
const summaries = ref<OntologySummary[]>([])
const listTotal = ref(0)
const listPage = ref(1)
const listSize = ref(6)
const keyword = ref('')
const listLoading = ref(false)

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

// 模型本体新建/编辑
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
})
const ontologyRules: FormRules = {
  name: [{ required: true, message: '请输入模型本体名称', trigger: 'blur' }],
}
function resetOntologyForm() {
  ontologyForm.name = ''
  ontologyForm.description = ''
  ontologyForm.semanticDescription = ''
  ontologyForm.orgId = ''
  ontologyForm.enabled = true
}
function openCreateOntology() {
  editingOntologyId.value = null
  resetOntologyForm()
  ontologyDialogVisible.value = true
}
function openEditOntology(row: OntologySummary) {
  editingOntologyId.value = row.id
  ontologyForm.name = row.name
  ontologyForm.description = row.description || ''
  ontologyForm.semanticDescription = row.semanticDescription || ''
  ontologyForm.orgId = row.orgId || ''
  ontologyForm.enabled = row.enabled !== false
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
    }
    if (editingOntologyId.value) {
      await ontologyApi.update(editingOntologyId.value, payload)
      ElMessage.success('模型本体已更新')
      ontologyDialogVisible.value = false
      await loadSummaries()
      if (current.value?.id === editingOntologyId.value) {
        await loadDetail(editingOntologyId.value)
      }
    } else {
      const res = await ontologyApi.create(payload)
      ElMessage.success('模型本体已创建')
      ontologyDialogVisible.value = false
      await loadSummaries()
      if (res?.id) await loadDetail(res.id)
    }
  } finally {
    ontologySaving.value = false
  }
}
async function removeOntology(row: OntologySummary) {
  await ElMessageBox.confirm(`确认删除模型本体「${row.name}」？画布中的对象与关联关系将一并删除。`, '删除模型本体', {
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
  node.x = Math.max(0, Math.round(dragState.originX + (e.clientX - dragState.startX) / zoom.value))
  node.y = Math.max(0, Math.round(dragState.originY + (e.clientY - dragState.startY) / zoom.value))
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
    x: Math.max(0, Math.round(x)),
    y: Math.max(0, Math.round(y)),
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
    ElMessage.warning('请先选择或新建一个模型本体')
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

// 渲染连线
const renderedEdges = computed(() => {
  return graph.value.edges
    .map((edge) => {
      const from = graph.value.nodes.find((n) => n.id === edge.from)
      const to = graph.value.nodes.find((n) => n.id === edge.to)
      if (!from || !to) return null
      const p1 = anchorPoint(from, edge.fromAnchor)
      const p2 = anchorPoint(to, edge.toAnchor)
      return {
        edge,
        x1: p1.x,
        y1: p1.y,
        x2: p2.x,
        y2: p2.y,
        labelX: (p1.x + p2.x) / 2,
        labelY: (p1.y + p2.y) / 2,
        label: edge.label || '',
      }
    })
    .filter((item): item is NonNullable<typeof item> => !!item)
})

// 对象属性编辑
const nodeDialogVisible = ref(false)
const nodeDraft = reactive<{
  id: string
  kind: string
  name: string
  note: string
  fields: OntologyField[]
}>({ id: '', kind: '', name: '', note: '', fields: [] })
const nodeSampleJson = ref('')
function openNodeEditor(node: OntologyNode) {
  nodeDraft.id = node.id
  nodeDraft.kind = node.kind
  nodeDraft.name = node.name
  nodeDraft.note = node.note || ''
  nodeDraft.fields = (node.fields || []).map((f, idx) => normalizeField(JSON.parse(JSON.stringify(f)) as OntologyField, idx))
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
  nodeDialogVisible.value = false
}

// 关联线编辑
const edgeDialogVisible = ref(false)
const edgeForm = reactive({ id: '', cardinality: '1:N', label: '', description: '' })
const edgeSourceName = ref('')
const edgeTargetName = ref('')
function openNewEdgeDialog(from: string, fromAnchor: string, to: string, toAnchor: string) {
  pendingEdge.value = { from, fromAnchor, to, toAnchor }
  edgeForm.id = ''
  edgeForm.cardinality = '1:N'
  edgeForm.label = ''
  edgeForm.description = ''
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
  edgeSourceName.value = graph.value.nodes.find((n) => n.id === edge.from)?.name || '起点'
  edgeTargetName.value = graph.value.nodes.find((n) => n.id === edge.to)?.name || '终点'
  selectedEdgeId.value = edge.id
  edgeDialogVisible.value = true
}
function saveEdgeEditor() {
  if (edgeForm.id) {
    const edge = graph.value.edges.find((e) => e.id === edgeForm.id)
    if (edge) {
      edge.cardinality = edgeForm.cardinality
      edge.label = edgeForm.label.trim()
      edge.description = edgeForm.description.trim()
    }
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
    graph.value.edges.push(edge)
    selectedEdgeId.value = edge.id
  }
  pendingEdge.value = null
  edgeDialogVisible.value = false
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
    ElMessage.success('模型本体画布已保存')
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

onMounted(async () => {
  window.addEventListener('keydown', handleMaxKeydown)
  document.addEventListener('mousedown', handleOutsideMouseDown)
  await Promise.all([loadOrgs(), loadSummaries(), loadResources()])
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
.ontology-canvas-panel { flex: 1; min-width: 0; display: flex; flex-direction: column; padding: 12px; min-height: 0; height: 100%; }
.panel-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; margin-bottom: 10px; flex-shrink: 0; min-height: 36px; }
.canvas-toolbar { min-height: 36px; }
.panel-title { font-size: 14px; font-weight: 600; color: var(--text-primary); }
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
.canvas-stage { position: absolute; left: 0; top: 0; width: 4000px; height: 3000px; transform-origin: 0 0; }
.edge-layer { position: absolute; left: 0; top: 0; overflow: visible; pointer-events: none; }
.edge-group { pointer-events: all; cursor: pointer; }
.edge-hit { stroke: transparent; stroke-width: 14; pointer-events: stroke; }
.edge-line { stroke: #576B95; stroke-width: 1.8; pointer-events: none; }
.edge-group.active .edge-line { stroke: #07C160; stroke-width: 2.5; }
.edge-label-bg { fill: #fff; stroke: #cfd8e3; pointer-events: none; }
.edge-group.active .edge-label-bg { stroke: #07C160; }
.edge-label { font-size: 11px; fill: #3b4d63; pointer-events: none; user-select: none; }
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
.fields-editor-head { display: flex; align-items: center; justify-content: space-between; margin: 4px 0 8px; }
.section-title-inline { font-size: 13px; font-weight: 600; color: var(--text-primary); }
.range-inputs { display: flex; align-items: center; gap: 4px; }
.range-inputs span { color: #999; flex-shrink: 0; }
.edge-direction { font-size: 13px; color: var(--text-primary); font-weight: 500; }
.field-hint { font-size: 11px; color: var(--text-secondary); line-height: 1.5; margin-top: 3px; }
</style>
