{{/*
Expand the name of the chart.
*/}}
{{- define "simplepoint.name" -}}
{{- default .Chart.Name .Values.nameOverride | trunc 63 | trimSuffix "-" }}
{{- end }}

{{/*
Create a default fully qualified app name.
*/}}
{{- define "simplepoint.fullname" -}}
{{- if .Values.fullnameOverride }}
{{- .Values.fullnameOverride | trunc 63 | trimSuffix "-" }}
{{- else }}
{{- $name := default .Chart.Name .Values.nameOverride }}
{{- if contains $name .Release.Name }}
{{- .Release.Name | trunc 63 | trimSuffix "-" }}
{{- else }}
{{- printf "%s-%s" .Release.Name $name | trunc 63 | trimSuffix "-" }}
{{- end }}
{{- end }}
{{- end }}

{{/*
Create chart name and version as used by the chart label.
*/}}
{{- define "simplepoint.chart" -}}
{{- printf "%s-%s" .Chart.Name .Chart.Version | replace "+" "_" | trunc 63 | trimSuffix "-" }}
{{- end }}

{{/*
Validate deploymentMode value.
*/}}
{{- define "simplepoint.validateMode" -}}
{{- if and (ne .Values.deploymentMode "microservices") (ne .Values.deploymentMode "standalone") }}
{{- fail (printf "Unsupported deploymentMode %q: must be 'microservices' or 'standalone'" .Values.deploymentMode) }}
{{- end }}
{{- end }}

{{/*
Common labels.
*/}}
{{- define "simplepoint.labels" -}}
helm.sh/chart: {{ include "simplepoint.chart" . }}
{{ include "simplepoint.selectorLabels" . }}
{{- if .Chart.AppVersion }}
app.kubernetes.io/version: {{ .Chart.AppVersion | quote }}
{{- end }}
app.kubernetes.io/managed-by: {{ .Release.Service }}
app.kubernetes.io/part-of: simplepoint
simplepoint.org/deployment-mode: {{ .Values.deploymentMode | quote }}
{{- end }}

{{/*
Base selector labels.
*/}}
{{- define "simplepoint.selectorLabels" -}}
app.kubernetes.io/name: {{ include "simplepoint.name" . }}
app.kubernetes.io/instance: {{ .Release.Name }}
{{- end }}

{{/*
Component-specific selector labels.
Usage: include "simplepoint.componentSelectorLabels" (dict "root" . "component" "common")
*/}}
{{- define "simplepoint.componentSelectorLabels" -}}
{{ include "simplepoint.selectorLabels" .root }}
app.kubernetes.io/component: {{ .component | quote }}
{{- end }}

{{/*
Component-specific labels.
Usage: include "simplepoint.componentLabels" (dict "root" . "component" "common")
*/}}
{{- define "simplepoint.componentLabels" -}}
{{ include "simplepoint.labels" .root }}
app.kubernetes.io/component: {{ .component | quote }}
{{- end }}

{{/*
Full Kubernetes resource name for a component.
Usage: include "simplepoint.componentFullname" (dict "root" . "component" "common")
*/}}
{{- define "simplepoint.componentFullname" -}}
{{- printf "%s-%s" (include "simplepoint.fullname" .root) .component | trunc 63 | trimSuffix "-" }}
{{- end }}

{{/*
ServiceAccount name.
*/}}
{{- define "simplepoint.serviceAccountName" -}}
{{- if .Values.serviceAccount.create }}
{{- default (include "simplepoint.fullname" .) .Values.serviceAccount.name }}
{{- else }}
{{- default "default" .Values.serviceAccount.name }}
{{- end }}
{{- end }}

{{/*
Resolve full container image reference.
Usage: include "simplepoint.image" (dict "root" . "image" .Values.standalone.image)
*/}}
{{- define "simplepoint.image" -}}
{{- $registry := .root.Values.global.imageRegistry -}}
{{- $repo := .image.repository -}}
{{- $tag := coalesce .image.tag .root.Values.global.imageTag .root.Chart.AppVersion -}}
{{- if $registry -}}
{{- printf "%s/%s:%s" $registry $repo $tag -}}
{{- else -}}
{{- printf "%s:%s" $repo $tag -}}
{{- end -}}
{{- end }}

{{/*
Shared Prometheus scrape pod annotations.
Usage: include "simplepoint.prometheusAnnotations" (dict "root" . "port" 8080)
*/}}
{{- define "simplepoint.prometheusAnnotations" -}}
{{- if and .root.Values.observability.prometheus.enabled .root.Values.observability.prometheus.scrapeAnnotations }}
prometheus.io/scrape: "true"
prometheus.io/path: {{ .root.Values.observability.prometheus.path | quote }}
prometheus.io/port: {{ .port | quote }}
{{- end }}
{{- end }}

{{/*
Common secret-backed environment variables shared by workloads.
Usage: include "simplepoint.secretEnv" (dict "root" . "dbRequired" true "serviceClientSecretKey" "SIMPLEPOINT_COMMON_SERVICE_CLIENT_SECRET")
*/}}
{{- define "simplepoint.secretEnv" -}}
{{- $root := .root -}}
{{- if .dbRequired }}
- name: SIMPLEPOINT_POSTGRES_USERNAME
  valueFrom:
    secretKeyRef:
      name: {{ $root.Values.secretRefs.postgres.existingSecret | quote }}
      key: {{ $root.Values.secretRefs.postgres.usernameKey | quote }}
- name: SIMPLEPOINT_POSTGRES_PASSWORD
  valueFrom:
    secretKeyRef:
      name: {{ $root.Values.secretRefs.postgres.existingSecret | quote }}
      key: {{ $root.Values.secretRefs.postgres.passwordKey | quote }}
- name: SPRING_DATASOURCE_USERNAME
  valueFrom:
    secretKeyRef:
      name: {{ $root.Values.secretRefs.postgres.existingSecret | quote }}
      key: {{ $root.Values.secretRefs.postgres.usernameKey | quote }}
- name: SPRING_DATASOURCE_PASSWORD
  valueFrom:
    secretKeyRef:
      name: {{ $root.Values.secretRefs.postgres.existingSecret | quote }}
      key: {{ $root.Values.secretRefs.postgres.passwordKey | quote }}
{{- end }}
{{- if $root.Values.secretRefs.redis.existingSecret }}
- name: SIMPLEPOINT_REDIS_PASSWORD
  valueFrom:
    secretKeyRef:
      name: {{ $root.Values.secretRefs.redis.existingSecret | quote }}
      key: {{ $root.Values.secretRefs.redis.passwordKey | quote }}
      optional: true
- name: SPRING_DATA_REDIS_PASSWORD
  valueFrom:
    secretKeyRef:
      name: {{ $root.Values.secretRefs.redis.existingSecret | quote }}
      key: {{ $root.Values.secretRefs.redis.passwordKey | quote }}
      optional: true
{{- end }}
{{- if and $root.Values.rabbitmq.enabled $root.Values.secretRefs.rabbitmq.existingSecret }}
- name: SPRING_RABBITMQ_USERNAME
  valueFrom:
    secretKeyRef:
      name: {{ $root.Values.secretRefs.rabbitmq.existingSecret | quote }}
      key: {{ $root.Values.secretRefs.rabbitmq.usernameKey | quote }}
      optional: true
- name: SPRING_RABBITMQ_PASSWORD
  valueFrom:
    secretKeyRef:
      name: {{ $root.Values.secretRefs.rabbitmq.existingSecret | quote }}
      key: {{ $root.Values.secretRefs.rabbitmq.passwordKey | quote }}
      optional: true
{{- end }}
{{- if and $root.Values.minio.enabled $root.Values.secretRefs.minio.existingSecret }}
- name: SIMPLEPOINT_MINIO_ROOT_USER
  valueFrom:
    secretKeyRef:
      name: {{ $root.Values.secretRefs.minio.existingSecret | quote }}
      key: {{ $root.Values.secretRefs.minio.accessKeyKey | quote }}
      optional: true
- name: SIMPLEPOINT_MINIO_ROOT_PASSWORD
  valueFrom:
    secretKeyRef:
      name: {{ $root.Values.secretRefs.minio.existingSecret | quote }}
      key: {{ $root.Values.secretRefs.minio.secretKeyKey | quote }}
      optional: true
{{- end }}
{{- if and $root.Values.consul.enabled $root.Values.secretRefs.consul.existingSecret (eq $root.Values.deploymentMode "microservices") }}
- name: CONSUL_HTTP_TOKEN
  valueFrom:
    secretKeyRef:
      name: {{ $root.Values.secretRefs.consul.existingSecret | quote }}
      key: {{ $root.Values.secretRefs.consul.tokenKey | quote }}
      optional: true
{{- end }}
{{- if and .serviceClientSecretKey $root.Values.secretRefs.serviceAuth.existingSecret }}
- name: {{ .serviceClientSecretKey }}
  valueFrom:
    secretKeyRef:
      name: {{ $root.Values.secretRefs.serviceAuth.existingSecret | quote }}
      key: {{ .serviceClientSecretKey | quote }}
      optional: true
{{- end }}
{{- end }}
