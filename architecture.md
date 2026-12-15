# Inventory Reconciliation Workflow (ERP vs. WMS) — Architecture & Implementation Blueprint

## 1. Overview
This project is a Proof of Concept (POC) built with **Orkes Conductor** and the **Conductor Java SDK** (`conductor-oss/java-sdk`) as a standalone **Java Maven** application.

The system orchestrates automated **Inventory Reconciliation** between an **ERP** (Enterprise Resource Planning) system and a **WMS** (Warehouse Management System). While ERP and WMS data sources are mocked for this POC, the orchestration flow is designed with production-grade durability:
1. **Parallel Data Ingestion**: Fetch ERP and WMS inventory snapshots concurrently.
2. **Reconciliation Engine**: Compare stock levels SKU-by-SKU to detect variances.
3. **Investigation Layer**: Automatically investigate root causes (e.g., in-transit shipments, unposted goods receipts, damaged goods) when discrepancies are found.
4. **Human-in-the-Loop (HITL) Verification**: Durably pause execution with an **infinite wait** until a human operator reviews the investigation report and approves or rejects the adjustment.
5. **Stock Update**: Apply approved inventory adjustments and record an audit trail.

---

## 2. Tech Stack & Prerequisites

- **Java**: 21+
- **Build Tool**: Apache Maven 3.8+
- **Orchestrator**: Orkes Conductor (Developer Edition or Enterprise Cluster)
- **SDK**: `org.conductoross:conductor-client` (from [conductor-oss/java-sdk](https://github.com/conductor-oss/java-sdk))
- **AI Agent Tooling**: [Conductor Skills](https://github.com/conductor-oss/conductor-skills)

### Environment Configuration (`.env`)
Create a `.env` file in the project root (do not commit to source control):

```bash
export CONDUCTOR_SERVER_URL=https://developer.orkescloud.com/api
export CONDUCTOR_AUTH_KEY=<your-key-id>
export CONDUCTOR_AUTH_SECRET=<your-key-secret>
```

Load the variables before running the application:
```bash
source .env
```

---

## 3. Workflow Architecture

### Workflow Name
`inventory_reconciliation_workflow` (Version `1`)

### End-to-End Flow Diagram

```mermaid
flowchart TD
    Start([Start: warehouseId, reconciliationDate]) --> Fork{FORK_JOIN}
    
    Fork --> FetchERP[SIMPLE: fetch_erp_inventory]
    Fork --> FetchWMS[SIMPLE: fetch_wms_inventory]
    
    FetchERP --> Join[JOIN]
    FetchWMS --> Join
    
    Join --> Reconcile[SIMPLE: reconcile_inventory]
    Reconcile --> CheckDiscrepancy{SWITCH: hasDiscrepancies}
    
    CheckDiscrepancy -- "false (Clean)" --> LogSuccess[SIMPLE: log_reconciliation_success]
    LogSuccess --> EndClean([End: COMPLETED])
    
    CheckDiscrepancy -- "true (Issues Found)" --> Investigate[SIMPLE: investigate_discrepancies]
    Investigate --> HumanWait[WAIT: human_approval_wait<br/>Infinite Wait / No Timeout]
    
    HumanWait --> CheckApproval{SWITCH: decision}
    
    CheckApproval -- "APPROVED" --> UpdateStock[SIMPLE: update_stock]
    UpdateStock --> EndUpdated([End: COMPLETED - Stock Updated])
    
    CheckApproval -- "REJECTED" --> LogReject[SIMPLE: log_rejection]
    LogReject --> EndRejected([End: COMPLETED - Rejected])
```

---

## 4. Task & Worker Specifications

### 4.1 `fetch_erp_inventory` (SIMPLE Worker)
- **Purpose**: Fetches current stock levels from the mock ERP datastore for the given `warehouseId`.
- **Input**: `{ "warehouseId": "${workflow.input.warehouseId}" }`
- **Output**:
  ```json
  {
    "source": "ERP",
    "warehouseId": "WH-001",
    "items": [
      { "sku": "SKU-100", "quantity": 100 },
      { "sku": "SKU-200", "quantity": 50 }
    ]
  }
  ```

### 4.2 `fetch_wms_inventory` (SIMPLE Worker)
- **Purpose**: Fetches physical stock counts from the mock WMS datastore for the given `warehouseId`.
- **Input**: `{ "warehouseId": "${workflow.input.warehouseId}" }`
- **Output**:
  ```json
  {
    "source": "WMS",
    "warehouseId": "WH-001",
    "items": [
      { "sku": "SKU-100", "quantity": 95 },
      { "sku": "SKU-200", "quantity": 50 }
    ]
  }
  ```

### 4.3 `reconcile_inventory` (SIMPLE Worker)
- **Purpose**: Joins ERP and WMS snapshots by `sku`, calculates `variance = wmsQty - erpQty`, and flags any non-zero variances.
- **Input**:
  - `erpItems`: `${fetch_erp_inventory_ref.output.items}`
  - `wmsItems`: `${fetch_wms_inventory_ref.output.items}`
- **Output**:
  ```json
  {
    "hasDiscrepancies": true,
    "discrepancyCount": 1,
    "discrepancies": [
      {
        "sku": "SKU-100",
        "erpQty": 100,
        "wmsQty": 95,
        "variance": -5
      }
    ]
  }
  ```

### 4.4 `investigate_discrepancies` (SIMPLE Worker — Investigation Layer)
- **Purpose**: For each discrepant SKU, queries mock operational logs (in-transit shipments, pending goods receipts, damaged/quarantined bins) to determine probable root causes and propose a stock adjustment.
- **Input**:
  - `warehouseId`: `${workflow.input.warehouseId}`
  - `discrepancies`: `${reconcile_inventory_ref.output.discrepancies}`
- **Output**:
  ```json
  {
    "investigationId": "INV-2026-001",
    "findings": [
      {
        "sku": "SKU-100",
        "variance": -5,
        "probableCause": "3 units marked DAMAGED in Bin B4; 2 units unposted outbound shipment",
        "recommendedAction": "ADJUST_ERP_TO_WMS",
        "proposedErpQty": 95
      }
    ],
    "summary": "1 SKU discrepancy investigated. Ready for human approval."
  }
  ```

### 4.5 `human_approval_wait` (WAIT Task — Infinite Human-in-the-Loop)
- **Purpose**: Durably pauses the workflow until a human reviewer verifies the investigation findings and submits a decision.
- **Infinite Wait Configuration**:
  - Task Type: `WAIT`
  - **Do NOT set `duration` or `until`** in `inputParameters`.
  - Set `timeoutSeconds: 0` and `responseTimeoutSeconds: 0` so the task waits indefinitely without timing out or consuming worker threads.
- **Input (for reviewer context in Orkes UI)**:
  - `warehouseId`: `${workflow.input.warehouseId}`
  - `investigationId`: `${investigate_discrepancies_ref.output.investigationId}`
  - `findings`: `${investigate_discrepancies_ref.output.findings}`
- **Expected Signal Output (provided by Human / API / Conductor Skills)**:
  ```json
  {
    "decision": "APPROVED",
    "reviewer": "ops.manager@company.com",
    "comments": "Verified damaged units in Bin B4. Approved ERP adjustment."
  }
  ```

### 4.6 `update_stock` (SIMPLE Worker)
- **Purpose**: Executes only if `human_approval_wait` is signaled with `decision == "APPROVED"`. Applies the approved adjustments to the mock ERP/WMS store and logs an audit entry.
- **Input**:
  - `warehouseId`: `${workflow.input.warehouseId}`
  - `findings`: `${investigate_discrepancies_ref.output.findings}`
  - `reviewer`: `${human_approval_wait_ref.output.reviewer}`
- **Output**:
  ```json
  {
    "status": "STOCK_UPDATED",
    "updatedSkus": ["SKU-100"],
    "auditId": "AUD-2026-001"
  }
  ```

### 4.7 `log_reconciliation_success` & `log_rejection` (SIMPLE Workers)
- **`log_reconciliation_success`**: Records a clean reconciliation run when `hasDiscrepancies == false`.
- **`log_rejection`**: Records the human reviewer's rejection reason and escalates/closes the workflow without mutating stock.

---

## 5. Maven Project Structure

```text
inventory-reconciliation-poc/
├── .env                                    # Orkes credentials (gitignored)
├── .gitignore
├── architecture.md                         # This architecture blueprint
├── pom.xml                                 # Maven config with conductor-client
└── src/
    └── main/
        ├── java/com/poc/reconciliation/
        │   ├── ReconciliationApp.java      # Main entry point: registers workflow, starts workers, optional trigger
        │   ├── config/
        │   │   └── ConductorConfig.java    # Reads CONDUCTOR_SERVER_URL, AUTH_KEY, AUTH_SECRET
        │   ├── model/
        │   │   ├── InventoryItem.java
        │   │   ├── Discrepancy.java
        │   │   └── InvestigationFinding.java
        │   ├── mock/
        │   │   └── MockInventoryStore.java # In-memory mock ERP, WMS, and movement/damage logs
        │   ├── worker/
        │   │   ├── FetchErpWorker.java
        │   │   ├── FetchWmsWorker.java
        │   │   ├── ReconcileWorker.java
        │   │   ├── InvestigateWorker.java
        │   │   ├── UpdateStockWorker.java
        │   │   └── AuditLogWorkers.java
        │   └── workflow/
        │       └── ReconciliationWorkflowDef.java # Builds & registers the Conductor WorkflowDef
        └── resources/
            └── logback.xml
```

### Key Maven Dependency (`pom.xml`)
Use the official Conductor Java SDK from Maven Central:
```xml
<dependency>
    <groupId>org.conductoross</groupId>
    <artifactId>conductor-client</artifactId>
    <version>${conductor.sdk.version}</version> <!-- Use latest stable from Maven Central -->
</dependency>
```

---

## 6. Mock Data Scenarios (for POC Testing)

`MockInventoryStore` should support two deterministic warehouse IDs so both branches of the workflow can be easily demonstrated:

1. **`WH-CLEAN` (Happy Path — No Discrepancies)**
   - ERP and WMS quantities match for all SKUs.
   - Flow: `FORK_JOIN` → `reconcile_inventory` → `log_reconciliation_success` → `COMPLETED`.
2. **`WH-ISSUE` (Discrepancy + Investigation + Infinite HITL Wait + Stock Update)**
   - ERP has `SKU-100: 100`, `SKU-200: 50`, `SKU-300: 20`.
   - WMS has `SKU-100: 95`, `SKU-200: 50`, `SKU-300: 25`.
   - Flow: `FORK_JOIN` → `reconcile_inventory` → `investigate_discrepancies` → `human_approval_wait` (pauses indefinitely) → upon signal `APPROVED` → `update_stock` → `COMPLETED`.

---

## 7. Running & Signaling the Workflow

### 1. Build & Start Workers
```bash
source .env
mvn clean compile exec:java -Dexec.mainClass="com.poc.reconciliation.ReconciliationApp"
```

### 2. Trigger Workflow Execution
Trigger via CLI, Orkes UI, or Conductor Skills:
```json
{
  "warehouseId": "WH-ISSUE",
  "reconciliationDate": "2026-12-15"
}
```

### 3. Signal Human Approval (Resume Infinite Wait)
Once the workflow reaches `human_approval_wait`, it remains `RUNNING` (task status `IN_PROGRESS`) indefinitely. Resume it using Conductor Skills or the Orkes UI/API:
- **Approve**: Signal `human_approval_wait_ref` with:
  ```json
  {
    "decision": "APPROVED",
    "reviewer": "ops.lead@company.com",
    "comments": "Verified physical count, proceed with ERP stock update."
  }
  ```
- **Reject**: Signal `human_approval_wait_ref` with:
  ```json
  {
    "decision": "REJECTED",
    "reviewer": "ops.lead@company.com",
    "comments": "Recount required before adjusting stock."
  }
  ```

---

## 8. Implementation Guidelines for AI Coding Agent (Conductor Skills)

When generating this project from `architecture.md`:
1. Scaffold the Maven project (`pom.xml` with Java 21 and latest `org.conductoross:conductor-client`).
2. Configure `ApiClient` / `OrkesClients` using environment variables `CONDUCTOR_SERVER_URL`, `CONDUCTOR_AUTH_KEY`, and `CONDUCTOR_AUTH_SECRET`.
3. Implement all workers using `@WorkerTask` annotations and start them via `WorkflowTaskCoordinator` / `AnnotatedWorkerExecutor`.
4. Ensure the `WAIT` task (`human_approval_wait`) has **no `duration`, no `until`, and `timeoutSeconds = 0`** to guarantee an infinite wait.
5. Register `inventory_reconciliation_workflow` on startup (`overwrite = true` for POC convenience).
6. Verify the workflow definition compiles, registers cleanly against Orkes Developer Edition, and passes both `WH-CLEAN` and `WH-ISSUE` test scenarios.