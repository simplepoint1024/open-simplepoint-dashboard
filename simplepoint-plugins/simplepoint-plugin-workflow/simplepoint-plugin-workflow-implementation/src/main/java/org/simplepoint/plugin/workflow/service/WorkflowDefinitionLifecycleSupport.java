package org.simplepoint.plugin.workflow.service;

import static org.simplepoint.plugin.workflow.api.model.WorkflowModels.MAX_BOUND_VERSIONS;
import static org.simplepoint.plugin.workflow.service.WorkflowAccess.allowed;
import static org.simplepoint.plugin.workflow.service.WorkflowAccess.requireAuthority;
import static org.simplepoint.plugin.workflow.service.WorkflowAccess.tenantId;
import static org.simplepoint.plugin.workflow.service.WorkflowAccess.userId;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.KEY;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.checksum;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.conflict;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.escapeLike;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.hasText;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.invalid;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.notFound;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.optional;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.required;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.io.IOException;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.flowable.bpmn.exceptions.XMLException;
import org.flowable.common.engine.api.FlowableException;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.repository.Deployment;
import org.flowable.engine.repository.ProcessDefinition;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.plugin.workflow.api.WorkflowException;
import org.simplepoint.plugin.workflow.api.WorkflowException.Code;
import org.simplepoint.plugin.workflow.api.WorkflowModelingException;
import org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes;
import org.simplepoint.plugin.workflow.api.model.WorkflowAutomationTopology;
import org.simplepoint.plugin.workflow.api.model.WorkflowFormContract;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.BoundDefinition;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.BoundVersion;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.CreateDefinitionCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.DefinitionDetail;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.DefinitionPermissions;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.DefinitionRevision;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.DefinitionSummary;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.PageResult;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.PublishDefinitionCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.UpdateDraftCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.VersionDetail;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.VersionSummary;
import org.simplepoint.plugin.workflow.entity.WorkflowDefinitionEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowDefinitionVersionEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowFormBindingEntity;
import org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.PageBounds;
import org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.Search;
import org.springframework.data.domain.Pageable;

/**
 * Definition query, draft lifecycle, offline/delete, immutable publication, version copy, and
 * active form binding helpers owned by {@link WorkflowCenterServiceImpl}.
 */
final class WorkflowDefinitionLifecycleSupport {

  private static final String ACTIVE_FORM_BINDINGS =
      " from WorkflowDefinitionEntity definition, WorkflowFormBindingEntity binding,"
          + " WorkflowDefinitionVersionEntity version where definition.tenantId = :tenant and"
          + " binding.tenantId = :tenant and binding.definitionId = definition.id and"
          + " binding.definitionVersion = definition.latestVersion and binding.id = version.id"
          + " and definition.status = 'PUBLISHED' and binding.provider = :provider and"
          + " binding.formId = :form and binding.formVersion = :version";

  private final EntityManager entityManager;
  private final RepositoryService repositoryService;
  private final BpmnDefinitionValidator bpmnValidator;
  private final ObjectMapper objectMapper;
  private final WorkflowFormContracts formContracts;
  private final WorkflowEngineSyncSupport engineSync;

  WorkflowDefinitionLifecycleSupport(
      final EntityManager entityManager,
      final RepositoryService repositoryService,
      final BpmnDefinitionValidator bpmnValidator,
      final ObjectMapper objectMapper,
      final WorkflowFormContracts formContracts,
      final WorkflowEngineSyncSupport engineSync) {
    this.entityManager = entityManager;
    this.repositoryService = repositoryService;
    this.bpmnValidator = bpmnValidator;
    this.objectMapper = objectMapper;
    this.formContracts = formContracts;
    this.engineSync = engineSync;
  }

  PageResult<DefinitionSummary> definitions(
      final String keyword, final int page, final int size) {
    final String tenant = tenantId();
    final PageBounds bounds = PageBounds.of(page, size);
    Search search = Search.of(keyword);
    String where =
        "d.tenantId = :tenant and (:search = '' or lower(d.key) like :pattern"
            + " escape '!' or lower(d.name) like :pattern escape '!' or"
            + " lower(coalesce(d.description, '')) like :pattern escape '!')";
    List<WorkflowDefinitionEntity> rows =
        entityManager
            .createQuery(
                "select d from WorkflowDefinitionEntity d where "
                    + where
                    + " order by d.createdAt desc, d.id desc",
                WorkflowDefinitionEntity.class)
            .setParameter("tenant", tenant)
            .setParameter("search", search.value())
            .setParameter("pattern", search.pattern())
            .setFirstResult(bounds.offset())
            .setMaxResults(bounds.size())
            .getResultList();
    long total =
        entityManager
            .createQuery(
                "select count(d) from WorkflowDefinitionEntity d where " + where, Long.class)
            .setParameter("tenant", tenant)
            .setParameter("search", search.value())
            .setParameter("pattern", search.pattern())
            .getSingleResult();
    return new PageResult<>(
        rows.stream().map(this::definitionSummary).toList(), bounds.page(), bounds.size(), total);
  }

  PageResult<DefinitionSummary> queryDefinitions(
      final Map<String, String> filters, final Pageable page) {
    requireAuthority(WorkflowResourceCodes.DEFINITIONS_VIEW);
    final String tenant = tenantId();
    Map<String, String> columns = new LinkedHashMap<>(filters == null ? Map.of() : filters);
    Search keyword = Search.of(columns.remove("keyword"));
    return WorkflowReadPages.query(
        entityManager,
        WorkflowDefinitionEntity.class,
        DefinitionSummary.class,
        columns,
        page,
        "updatedAt",
        Set.of("name", "key", "category", "description"),
        (cb, query, root) -> {
          var own = cb.equal(root.get("tenantId"), tenant);
          if (keyword.value().isBlank()) {
            return own;
          }
          return cb.and(
              own,
              cb.or(
                  cb.like(cb.lower(root.get("name")), keyword.pattern(), '!'),
                  cb.like(cb.lower(root.get("key")), keyword.pattern(), '!'),
                  cb.like(cb.lower(root.get("description")), keyword.pattern(), '!')));
        },
        this::definitionSummary);
  }

  Map<String, Object> definitionsSchema() {
    requireAuthority(WorkflowResourceCodes.DEFINITIONS_VIEW);
    tenantId();
    return WorkflowReadPages.schema(
        DefinitionSummary.class,
        "workflow.definition",
        Map.of("status", List.of("DRAFT", "PUBLISHED", "OFFLINE")));
  }

  DefinitionPermissions definitionPermissions() {
    tenantId();
    return new DefinitionPermissions(
        allowed(WorkflowResourceCodes.DEFINITIONS_CREATE),
        allowed(WorkflowResourceCodes.DEFINITIONS_EDIT),
        allowed(WorkflowResourceCodes.DEFINITIONS_PUBLISH),
        allowed(WorkflowResourceCodes.DEFINITIONS_COPY_VERSION),
        allowed(WorkflowResourceCodes.INSTANCES_START),
        WorkflowAccess.canDelete(
            WorkflowResourceCodes.DEFINITIONS_VIEW, WorkflowResourceCodes.DEFINITIONS_DELETE),
        allowed(WorkflowResourceCodes.DEFINITIONS_OFFLINE));
  }

  DefinitionDetail createDefinition(final CreateDefinitionCommand command) {
    requireAuthority(WorkflowResourceCodes.DEFINITIONS_CREATE);
    final String tenant = tenantId();
    if (command == null) {
      throw invalid("请填写流程定义");
    }
    String key = required(command.key(), "流程标识不能为空", 80);
    if (!KEY.matcher(key).matches()) {
      throw invalid("流程标识必须以字母开头，只能包含字母、数字、下划线和短横线");
    }
    Long duplicates =
        entityManager
            .createQuery(
                "select count(d) from WorkflowDefinitionEntity d"
                    + " where d.tenantId = :tenant and d.key = :key",
                Long.class)
            .setParameter("tenant", tenant)
            .setParameter("key", key)
            .getSingleResult();
    if (duplicates > 0L) {
      throw conflict("当前工作空间已存在流程标识 " + key);
    }
    String name = required(command.name(), "流程名称不能为空", 160);
    Instant now = Instant.now();
    WorkflowDefinitionEntity definition = new WorkflowDefinitionEntity();
    definition.setId(UUID.randomUUID().toString());
    definition.setTenantId(tenant);
    definition.setKey(key);
    definition.setName(name);
    definition.setCategory(optional(command.category(), 80, "流程分类"));
    definition.setDescription(optional(command.description(), 1000, "流程说明"));
    definition.setStatus("DRAFT");
    definition.setLatestVersion(0);
    definition.setDraftRevision(1L);
    definition.setDraftXml(WorkflowBpmnTemplates.approval(key, name));
    definition.setDraftFormContract(formContracts.write(WorkflowFormContract.empty()));
    definition.setCreatedBy(userId());
    definition.setCreatedAt(now);
    definition.setUpdatedAt(now);
    entityManager.persist(definition);
    return detail(definition);
  }

  DefinitionDetail definition(final String definitionId) {
    return detail(requireDefinition(definitionId, false));
  }

  DefinitionDetail updateDraft(final String definitionId, final UpdateDraftCommand command) {
    requireAuthority(WorkflowResourceCodes.DEFINITIONS_EDIT);
    if (command == null) {
      throw invalid("请提交流程草稿");
    }
    WorkflowDefinitionEntity definition = requireDefinition(definitionId, true);
    requireRevision(definition, command.expectedRevision());
    String xml = required(command.bpmnXml(), "BPMN XML 不能为空", 2_000_000);
    // Omitted contracts preserve existing integrations for older API clients, rather than clearing
    // them.
    String contract =
        command.formContract() == null
            ? definition.getDraftFormContract()
            : formContracts.write(command.formContract());
    var validated = bpmnValidator.validate(xml, definition.getKey(), formContracts.read(contract));
    formContracts.validateTaskBindings(formContracts.read(contract), validated.userTaskIds());
    definition.setDraftFormContract(formContracts.write(formContracts.read(contract)));
    definition.setName(required(command.name(), "流程名称不能为空", 160));
    definition.setCategory(optional(command.category(), 80, "流程分类"));
    definition.setDescription(optional(command.description(), 1000, "流程说明"));
    definition.setDraftXml(xml);
    definition.setDraftRevision(definition.getDraftRevision() + 1L);
    definition.setUpdatedAt(Instant.now());
    return detail(definition);
  }

  void deleteDefinition(final String definitionId, final long expectedRevision) {
    WorkflowAccess.requireDeletion(
        WorkflowResourceCodes.DEFINITIONS_VIEW, WorkflowResourceCodes.DEFINITIONS_DELETE);
    WorkflowDefinitionEntity definition = requireDefinition(definitionId, true);
    if (!"OFFLINE".equals(definition.getStatus())
        && !("DRAFT".equals(definition.getStatus()) && definition.getLatestVersion() == 0)) {
      throw new WorkflowException(
          Code.DEFINITION_DELETE_BLOCKED,
          "A published definition must be taken offline before deletion");
    }
    requireRevision(definition, expectedRevision);
    if (definition.getLatestVersion() > 0) {
      var instances =
          entityManager
              .createQuery(
                  "select i.processInstanceId from WorkflowInstanceEntity i where i.tenantId ="
                      + " :tenant and i.definitionId = :id",
                  String.class)
              .setParameter("tenant", definition.getTenantId())
              .setParameter("id", definitionId)
              .setMaxResults(1)
              .getResultList();
      var externalForms =
          entityManager
              .createQuery(
                  "select b.id from WorkflowFormBindingEntity b where b.tenantId = :tenant and"
                      + " b.definitionId = :id",
                  String.class)
              .setParameter("tenant", definition.getTenantId())
              .setParameter("id", definitionId)
              .setMaxResults(1)
              .getResultList();
      if (!instances.isEmpty() || !externalForms.isEmpty()) {
        throw new WorkflowException(
            Code.DEFINITION_DELETE_BLOCKED,
            "A definition with process instances or external form bindings needs coordinated"
                + " deletion");
      }
      for (var version : ownedDefinitionVersions(definition)) {
        ProcessDefinition process = requireOwnedProcessDefinition(definition, version);
        if (!process.isSuspended()) {
          throw conflict("流程引擎版本尚未下线");
        }
        repositoryService.deleteDeployment(process.getDeploymentId(), false);
        entityManager.remove(version);
      }
    }
    entityManager.remove(definition);
  }

  void deleteDefinitions(final List<DefinitionRevision> selection) {
    if (selection == null
        || selection.isEmpty()
        || selection.size() > TablePagination.MAX_PAGE_SIZE) {
      throw invalid("无效的流程删除范围");
    }
    var revisions = new TreeMap<String, Long>();
    for (var item : selection) {
      if (item == null
          || item.id() == null
          || item.expectedRevision() == null
          || revisions.putIfAbsent(item.id(), item.expectedRevision()) != null) {
        throw invalid("所选流程必须有不同的标识和修订号");
      }
    }
    revisions.forEach(this::deleteDefinition);
  }

  void offlineDefinition(final String definitionId, final int expectedVersion) {
    requireAuthority(WorkflowResourceCodes.DEFINITIONS_VIEW);
    requireAuthority(WorkflowResourceCodes.DEFINITIONS_OFFLINE);
    var definition = requireDefinition(definitionId, true);
    if (expectedVersion < 1 || definition.getLatestVersion() != expectedVersion) {
      throw conflict("流程发布版本已变更，请刷新后重试");
    }
    if ("OFFLINE".equals(definition.getStatus())) {
      return;
    }
    if (!"PUBLISHED".equals(definition.getStatus())) {
      throw conflict("只有已发布流程可以下线");
    }
    for (var version : ownedDefinitionVersions(definition)) {
      ProcessDefinition process = requireOwnedProcessDefinition(definition, version);
      if (!process.isSuspended()) {
        repositoryService.suspendProcessDefinitionById(process.getId(), false, null);
      }
    }
    definition.setStatus("OFFLINE");
    definition.setDraftRevision(definition.getDraftRevision() + 1);
    definition.setUpdatedAt(Instant.now());
  }

  VersionSummary publish(final String definitionId, final PublishDefinitionCommand command) {
    requireAuthority(WorkflowResourceCodes.DEFINITIONS_PUBLISH);
    if (command == null) {
      throw invalid("请提交发布信息");
    }
    WorkflowDefinitionEntity definition = requireDefinition(definitionId, true);
    requireRevision(definition, command.expectedRevision());
    if ("OFFLINE".equals(definition.getStatus())) {
      throw conflict("流程已下线");
    }
    var validated =
        bpmnValidator.validate(
            definition.getDraftXml(),
            definition.getKey(),
            formContracts.read(definition.getDraftFormContract()));
    formContracts.validateTaskBindings(
        formContracts.read(definition.getDraftFormContract()), validated.userTaskIds());
    definition.setDraftFormContract(
        formContracts.write(formContracts.read(definition.getDraftFormContract())));
    engineSync.validatePublishedBindings(formContracts.read(definition.getDraftFormContract()));
    String checksum = snapshotChecksum(definition);
    var execution = BpmnExecutionCompiler.compile(definition.getDraftXml());
    if (checksum.equals(definition.getPublishedChecksum()) && definition.getLatestVersion() > 0) {
      var latest = requireVersion(definition, definition.getLatestVersion());
      if (execution.matchesDeployment(
          repositoryService.getDeploymentResourceNames(latest.getFlowableDeploymentId()))) {
        return versionSummary(latest);
      }
    }
    int nextVersion = definition.getLatestVersion() + 1;
    final String comment = optional(command.comment(), 500, "发布说明");
    try {
      var deploymentBuilder =
          repositoryService
              .createDeployment()
              .tenantId(definition.getTenantId())
              .name(definition.getName() + " v" + nextVersion)
              .category(definition.getCategory())
              .addString(definition.getKey() + ".bpmn20.xml", execution.xml());
      if (execution.transformed()) {
        deploymentBuilder.addString(BpmnExecutionCompiler.MANIFEST_RESOURCE, execution.manifest());
      }
      if (execution.diagramData()) {
        deploymentBuilder.addString(BpmnExecutionCompiler.DIAGRAM_RESOURCE, execution.manifest());
      }
      Deployment deployment = deploymentBuilder.deploy();
      List<ProcessDefinition> deployed =
          repositoryService.createProcessDefinitionQuery().deploymentId(deployment.getId()).list();
      if (deployed.size() != 1 || !definition.getKey().equals(deployed.get(0).getKey())) {
        throw new WorkflowException(Code.ENGINE_FAILURE, "Flowable 部署结果与流程标识不一致");
      }
      ProcessDefinition processDefinition = deployed.get(0);
      WorkflowDefinitionVersionEntity version = new WorkflowDefinitionVersionEntity();
      version.setId(UUID.randomUUID().toString());
      version.setDefinitionId(definition.getId());
      version.setTenantId(definition.getTenantId());
      version.setVersion(nextVersion);
      version.setBpmnXml(definition.getDraftXml());
      version.setFormContract(
          formContracts.write(formContracts.read(definition.getDraftFormContract())));
      version.setDefinitionName(definition.getName());
      version.setDefinitionCategory(definition.getCategory());
      version.setDefinitionDescription(definition.getDescription());
      version.setChecksumVersion(2);
      version.setChecksum(checksum);
      version.setComment(comment);
      version.setFlowableDeploymentId(deployment.getId());
      version.setFlowableProcessDefinitionId(processDefinition.getId());
      version.setPublishedBy(userId());
      version.setPublishedAt(Instant.now());
      entityManager.persist(version);
      var startBinding = formContracts.read(version.getFormContract()).startBinding();
      if (startBinding != null) {
        var index = new WorkflowFormBindingEntity();
        index.setId(version.getId());
        index.setTenantId(version.getTenantId());
        index.setDefinitionId(definitionId);
        index.setDefinitionVersion(nextVersion);
        index.setProvider(startBinding.provider());
        index.setFormId(startBinding.formId());
        index.setFormVersion(startBinding.version());
        entityManager.persist(index);
      }
      definition.setLatestVersion(nextVersion);
      definition.setPublishedChecksum(checksum);
      definition.setStatus("PUBLISHED");
      definition.setUpdatedAt(version.getPublishedAt());
      return versionSummary(version);
    } catch (WorkflowException exception) {
      throw exception;
    } catch (XMLException exception) {
      throw new WorkflowException(Code.VALIDATION, "BPMN XML 结构不符合规范，请检查节点顺序及定义", exception);
    } catch (FlowableException exception) {
      throw new WorkflowException(Code.ENGINE_FAILURE, "流程部署失败，请检查 BPMN 结构", exception);
    }
  }

  VersionDetail version(final String definitionId, final int version) {
    WorkflowDefinitionEntity definition = requireDefinition(definitionId, false);
    WorkflowDefinitionVersionEntity item = requireVersion(definition, version);
    return new VersionDetail(
        versionSummary(item),
        item.getBpmnXml(),
        item.getDefinitionName(),
        item.getDefinitionCategory(),
        item.getDefinitionDescription(),
        formContracts.read(item.getFormContract()));
  }

  DefinitionDetail copyVersionToDraft(
      final String definitionId, final int version, final long expectedRevision) {
    requireAuthority(WorkflowResourceCodes.DEFINITIONS_COPY_VERSION);
    WorkflowDefinitionEntity definition = requireDefinition(definitionId, true);
    requireRevision(definition, expectedRevision);
    WorkflowDefinitionVersionEntity source = requireVersion(definition, version);
    definition.setDraftXml(source.getBpmnXml());
    definition.setDraftFormContract(
        formContracts.write(formContracts.read(source.getFormContract())));
    // Legacy versions have no metadata snapshot; never fabricate historical metadata.
    if (source.getDefinitionName() != null) {
      definition.setName(source.getDefinitionName());
      definition.setCategory(source.getDefinitionCategory());
      definition.setDescription(source.getDefinitionDescription());
    }
    definition.setDraftRevision(definition.getDraftRevision() + 1L);
    definition.setUpdatedAt(Instant.now());
    return detail(definition);
  }

  List<BoundVersion> activeFormBindings(
      final String provider, final String formId, final int formVersion) {
    if (formVersion < 1) {
      throw invalid("表单版本无效");
    }
    var rows =
        entityManager
            .createQuery(
                "select definition.id, definition.latestVersion" + ACTIVE_FORM_BINDINGS,
                Object[].class)
            .setParameter("tenant", tenantId())
            .setParameter("provider", required(provider, "表单提供方不能为空", 80))
            .setParameter("form", required(formId, "表单标识不能为空", 160))
            .setParameter("version", formVersion)
            .setMaxResults(MAX_BOUND_VERSIONS + 1)
            .getResultList();
    return rows.stream().map(row -> new BoundVersion((String) row[0], (Integer) row[1])).toList();
  }

  PageResult<BoundDefinition> boundDefinitions(
      final String requestedProvider,
      final String requestedFormId,
      final int formVersion,
      final String keyword,
      final int page,
      final int size) {
    requireAuthority(WorkflowResourceCodes.INSTANCES_START);
    final String tenant = tenantId();
    final String provider = required(requestedProvider, "表单提供方不能为空", 80);
    final String formId = required(requestedFormId, "表单标识不能为空", 160);
    if (formVersion < 1) {
      throw invalid("表单版本无效");
    }
    final var bounds = PageBounds.of(page, size);
    final String search =
        hasText(keyword) ? "%" + escapeLike(required(keyword.trim(), "搜索条件无效", 160)) + "%" : "%";
    String from = ACTIVE_FORM_BINDINGS + " and version.definitionName like :search escape '!'";
    var query =
        entityManager.createQuery(
            "select version" + from + " order by version.publishedAt desc, version.id",
            WorkflowDefinitionVersionEntity.class);
    var count = entityManager.createQuery("select count(definition)" + from, Long.class);
    for (var target : List.of(query, count)) {
      target
          .setParameter("tenant", tenant)
          .setParameter("provider", provider)
          .setParameter("form", formId)
          .setParameter("version", formVersion)
          .setParameter("search", search);
    }
    var rows =
        query.setFirstResult(bounds.offset()).setMaxResults(bounds.size()).getResultList().stream()
            .map(
                definition ->
                    new BoundDefinition(
                        definition.getDefinitionId(),
                        definition.getDefinitionName(),
                        definition.getVersion(),
                        definition.getDefinitionDescription()))
            .toList();
    return new PageResult<>(rows, bounds.page(), bounds.size(), count.getSingleResult());
  }

  WorkflowAutomationTopology automationTopology(
      final String definitionId, final int definitionVersion) {
    requireAuthority(WorkflowResourceCodes.INSTANCES_START);
    var version = requireVersion(requireDefinition(definitionId, false), definitionVersion);
    requireExecutableVersion(version);
    return BpmnApprovalActions.topology(BpmnDefinitionValidator.parse(version.getBpmnXml()));
  }

  WorkflowDefinitionEntity requireDefinition(final String definitionId, final boolean lock) {
    String id = required(definitionId, "流程定义 ID 不能为空", 36);
    WorkflowDefinitionEntity definition =
        lock
            ? entityManager.find(WorkflowDefinitionEntity.class, id, LockModeType.PESSIMISTIC_WRITE)
            : entityManager.find(WorkflowDefinitionEntity.class, id);
    if (definition == null || !tenantId().equals(definition.getTenantId())) {
      throw notFound("流程定义不存在");
    }
    return definition;
  }

  WorkflowDefinitionVersionEntity requireVersion(
      final WorkflowDefinitionEntity definition, final int version) {
    if (version < 1) {
      throw invalid("流程版本必须大于 0");
    }
    List<WorkflowDefinitionVersionEntity> rows =
        entityManager
            .createQuery(
                "select v from WorkflowDefinitionVersionEntity v"
                    + " where v.tenantId = :tenant and v.definitionId = :definition"
                    + " and v.version = :version",
                WorkflowDefinitionVersionEntity.class)
            .setParameter("tenant", definition.getTenantId())
            .setParameter("definition", definition.getId())
            .setParameter("version", version)
            .setMaxResults(1)
            .getResultList();
    if (rows.isEmpty()) {
      throw notFound("流程版本不存在");
    }
    return rows.get(0);
  }

  /** Never reinterpret running instances or silently start an old, non-executing loop model. */
  void requireExecutableVersion(final WorkflowDefinitionVersionEntity version) {
    BpmnExecutionSurfacePolicy.validate(BpmnDefinitionValidator.parse(version.getBpmnXml()));
    String owner = BpmnExecutionCompiler.standardLoopOwner(version.getBpmnXml());
    if (owner != null
        && !repositoryService
            .getDeploymentResourceNames(version.getFlowableDeploymentId())
            .contains(BpmnExecutionCompiler.MANIFEST_RESOURCE)) {
      throw new WorkflowModelingException(
          "loopRepublish", "此历史版本尚未启用标准循环执行，请联系流程管理员检查配置并重新发布；原版本和运行中的事项不会被修改", owner);
    }
    String dataOwner =
        BpmnDiagramCompilation.owner(BpmnDefinitionValidator.parse(version.getBpmnXml()));
    if (dataOwner != null
        && !repositoryService
            .getDeploymentResourceNames(version.getFlowableDeploymentId())
            .contains(BpmnExecutionCompiler.DIAGRAM_RESOURCE)) {
      throw new WorkflowModelingException(
          "diagramRepublish", "此历史版本的数据图形尚未与执行变量隔离，请联系流程管理员检查并重新发布；原版本和运行中的事项不会被修改", dataOwner);
    }
  }

  private ProcessDefinition requireOwnedProcessDefinition(
      final WorkflowDefinitionEntity definition, final WorkflowDefinitionVersionEntity version) {
    var definitions =
        repositoryService
            .createProcessDefinitionQuery()
            .deploymentId(version.getFlowableDeploymentId())
            .listPage(0, 2);
    if (definitions.size() != 1) {
      throw conflict("流程引擎版本不可用");
    }
    ProcessDefinition process = definitions.getFirst();
    if (!definition.getTenantId().equals(process.getTenantId())
        || !version.getFlowableProcessDefinitionId().equals(process.getId())) {
      throw conflict("流程引擎版本不可用");
    }
    return process;
  }

  private List<WorkflowDefinitionVersionEntity> ownedDefinitionVersions(
      final WorkflowDefinitionEntity definition) {
    return entityManager
        .createQuery(
            "from WorkflowDefinitionVersionEntity v where v.tenantId = :tenant and v.definitionId ="
                + " :id order by v.version",
            WorkflowDefinitionVersionEntity.class)
        .setParameter("tenant", definition.getTenantId())
        .setParameter("id", definition.getId())
        .getResultList();
  }

  private DefinitionDetail detail(final WorkflowDefinitionEntity definition) {
    List<VersionSummary> versions =
        entityManager
            .createQuery(
                "select new"
                    + " org.simplepoint.plugin.workflow.api.model.WorkflowModels$VersionSummary("
                    + "v.id,v.version,v.checksum,v.comment,v.flowableProcessDefinitionId,v.publishedBy,v.publishedAt)"
                    + " from WorkflowDefinitionVersionEntity v where v.tenantId = :tenant and"
                    + " v.definitionId = :definition order by v.version desc",
                VersionSummary.class)
            .setParameter("tenant", definition.getTenantId())
            .setParameter("definition", definition.getId())
            .getResultList();
    return new DefinitionDetail(
        definitionSummary(definition),
        definition.getDraftXml(),
        versions,
        definitionPermissions(),
        formContracts.read(definition.getDraftFormContract()));
  }

  private DefinitionSummary definitionSummary(final WorkflowDefinitionEntity definition) {
    String draftChecksum =
        definition.getDraftFormContract() == null
            ? checksum(definition.getDraftXml())
            : snapshotChecksum(definition);
    return new DefinitionSummary(
        definition.getId(),
        definition.getKey(),
        definition.getName(),
        definition.getCategory(),
        definition.getDescription(),
        definition.getStatus(),
        definition.getLatestVersion(),
        definition.getDraftRevision(),
        !Objects.equals(draftChecksum, definition.getPublishedChecksum()),
        definition.getCreatedBy(),
        definition.getCreatedAt(),
        definition.getUpdatedAt());
  }

  private VersionSummary versionSummary(final WorkflowDefinitionVersionEntity version) {
    return new VersionSummary(
        version.getId(),
        version.getVersion(),
        version.getChecksum(),
        version.getComment(),
        version.getFlowableProcessDefinitionId(),
        version.getPublishedBy(),
        version.getPublishedAt());
  }

  private String snapshotChecksum(final WorkflowDefinitionEntity definition) {
    try {
      return checksum(
          objectMapper.writeValueAsString(
              Arrays.asList(
                  definition.getDraftXml(),
                  definition.getName(),
                  definition.getCategory(),
                  definition.getDescription(),
                  formContracts.read(definition.getDraftFormContract()))));
    } catch (IOException exception) {
      throw new WorkflowException(Code.VALIDATION, "流程快照无法序列化", exception);
    }
  }

  private static void requireRevision(
      final WorkflowDefinitionEntity definition, final long expectedRevision) {
    if (definition.getDraftRevision() != expectedRevision) {
      throw conflict("流程草稿已被其他操作更新，请刷新后重试");
    }
  }
}
