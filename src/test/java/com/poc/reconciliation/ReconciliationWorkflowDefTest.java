package com.poc.reconciliation;

import com.netflix.conductor.common.metadata.tasks.TaskType;
import com.netflix.conductor.common.metadata.workflow.WorkflowDef;
import com.netflix.conductor.common.metadata.workflow.WorkflowTask;
import com.poc.reconciliation.workflow.ReconciliationWorkflowDef;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReconciliationWorkflowDefTest {

    @Test
    void buildsValidWorkflowWithForkJoinSwitchesAndInfiniteWait() {
        WorkflowDef def = ReconciliationWorkflowDef.buildWorkflowDef();

        assertEquals("inventory_reconciliation_workflow", def.getName());
        assertEquals(1, def.getVersion());
        assertEquals(0L, def.getTimeoutSeconds());
        assertEquals(List.of("warehouseId", "reconciliationDate"), def.getInputParameters());

        List<WorkflowTask> topTasks = def.getTasks();
        assertEquals(4, topTasks.size());
        assertEquals(TaskType.FORK_JOIN.name(), topTasks.get(0).getType());
        assertEquals(TaskType.JOIN.name(), topTasks.get(1).getType());
        assertEquals(TaskType.SIMPLE.name(), topTasks.get(2).getType());
        assertEquals(TaskType.SWITCH.name(), topTasks.get(3).getType());

        WorkflowTask join = topTasks.get(1);
        assertEquals(List.of("fetch_erp_inventory_ref", "fetch_wms_inventory_ref"), join.getJoinOn());

        WorkflowTask discrepancySwitch = topTasks.get(3);
        assertEquals("value-param", discrepancySwitch.getEvaluatorType());
        assertTrue(discrepancySwitch.getDecisionCases().containsKey("false"));
        assertTrue(discrepancySwitch.getDecisionCases().containsKey("true"));

        List<WorkflowTask> trueBranch = discrepancySwitch.getDecisionCases().get("true");
        assertEquals(3, trueBranch.size());

        WorkflowTask waitTask = trueBranch.get(1);
        assertEquals(TaskType.WAIT.name(), waitTask.getType());
        assertEquals("human_approval_wait_ref", waitTask.getTaskReferenceName());
        assertFalse(waitTask.getInputParameters().containsKey("duration"));
        assertFalse(waitTask.getInputParameters().containsKey("until"));
        assertNotNull(waitTask.getTaskDefinition());
        assertEquals(0L, waitTask.getTaskDefinition().getTimeoutSeconds());
        assertEquals(0L, waitTask.getTaskDefinition().getResponseTimeoutSeconds());

        WorkflowTask approvalSwitch = trueBranch.get(2);
        assertEquals(TaskType.SWITCH.name(), approvalSwitch.getType());
        assertTrue(approvalSwitch.getDecisionCases().containsKey("APPROVED"));
        assertTrue(approvalSwitch.getDecisionCases().containsKey("REJECTED"));
    }
}

