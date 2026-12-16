package com.schaccs.service;

import com.schaccs.AuthenticatedTestSession;
import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.UserRole;
import com.schaccs.model.payroll.Employee;
import com.schaccs.model.payroll.PayrollItem;
import com.schaccs.model.payroll.PayrollRun;
import com.schaccs.repository.PersistenceService;
import com.schaccs.service.payroll.PayrollHistoryService;
import com.schaccs.service.payroll.PayrollService;
import com.schaccs.store.EmployeeStore;
import com.schaccs.store.PayrollStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PayrollHistoryRemittanceTest {

    private AuthenticatedTestSession session;

    @BeforeEach
    void setUp() {
        session = AuthenticatedTestSession.as("Test Bursar", UserRole.BURSAR);
        PersistenceService.getInstance().clearAll();
        PayrollStore.getInstance().clear();
        EmployeeStore.getInstance().clear();
    }

    @AfterEach
    void tearDown() {
        PersistenceService.getInstance().clearAll();
        PayrollStore.getInstance().clear();
        EmployeeStore.getInstance().clear();
        session.close();
    }

    private Employee employee(String number, String name, String bank, String branch, String account) {
        Employee e = new Employee();
        e.setEmployeeNumber(number);
        e.setFirstName(name);
        e.setLastName("");
        e.setBankName(bank);
        e.setBankBranch(branch);
        e.setBankAccountNumber(account);
        e.setEmploymentStatus(Employee.EmploymentStatus.ACTIVE);
        EmployeeStore.getInstance().getEmployees().add(e);
        return e;
    }

    private PayrollRun run(String id, String number, int month, int year, PayrollRun.PayrollStatus status) {
        PayrollRun r = PayrollRun.withId(id);
        r.setRunNumber(number);
        r.setMonth(month);
        r.setYear(year);
        r.setStatus(status);
        PayrollStore.getInstance().getPayrollRuns().add(r);
        return r;
    }

    private PayrollItem item(String runId, String empId, String empNo, String gross,
                             String paye, String nssf, String shif, String ahl,
                             String totalDed, String net) {
        PayrollItem it = new PayrollItem();
        it.setPayrollRunId(runId);
        it.setEmployeeId(empId);
        it.setEmployeeNumber(empNo);
        it.setEmployeeName("Emp " + empNo);
        it.setGrossPay(CurrencyConfig.money(gross));
        it.setPaye(CurrencyConfig.money(paye));
        it.setNssf(CurrencyConfig.money(nssf));
        it.setShif(CurrencyConfig.money(shif));
        it.setAhl(CurrencyConfig.money(ahl));
        it.setTotalDeductions(CurrencyConfig.money(totalDed));
        it.setNetPay(CurrencyConfig.money(net));
        PayrollStore.getInstance().getPayrollItems().add(it);
        return it;
    }

    @Test
    @DisplayName("payslip history is ordered by run period and includes reversed runs with status")
    void historyOrderedByPeriod() {
        Employee e = employee("EMP-001", "John", "Equity", "Bungoma", "0123456789");
        run("r-mar", "PR-2026-03", 3, 2026, PayrollRun.PayrollStatus.POSTED);
        run("r-jan", "PR-2026-01", 1, 2026, PayrollRun.PayrollStatus.POSTED);
        run("r-feb", "PR-2026-02", 2, 2026, PayrollRun.PayrollStatus.REVERSED);
        item("r-mar", e.getId(), "EMP-001", "50000", "5000", "1080", "1375", "75", "7530", "42470");
        item("r-jan", e.getId(), "EMP-001", "50000", "5000", "1080", "1375", "75", "7530", "42470");
        item("r-feb", e.getId(), "EMP-001", "50000", "4000", "1080", "1375", "75", "6530", "43470");
        // Another employee's item must not appear
        item("r-jan", "other-emp", "EMP-002", "30000", "2000", "1080", "825", "45", "3950", "26050");

        PayrollHistoryService service = new PayrollHistoryService();
        List<PayrollHistoryService.PayslipRecord> history = service.payslipHistory(e.getId());
        assertEquals(3, history.size());
        assertEquals("PR-2026-01", history.get(0).runNumber());
        assertEquals("PR-2026-02", history.get(1).runNumber());
        assertEquals("PR-2026-03", history.get(2).runNumber());
        assertEquals("Reversed", history.get(1).statusLabel());
        assertFalse(history.get(1).canExportPayslip(), "Reversed run payslip cannot be exported");
        assertTrue(history.get(0).canExportPayslip(), "Posted run payslip can be exported");
    }

    @Test
    @DisplayName("YTD totals sum only the employee's non-reversed runs in the selected year")
    void ytdTotalsAcrossRuns() {
        Employee e = employee("EMP-001", "John", "Equity", "Bungoma", "0123456789");
        run("r-jan", "PR-2026-01", 1, 2026, PayrollRun.PayrollStatus.POSTED);
        run("r-feb", "PR-2026-02", 2, 2026, PayrollRun.PayrollStatus.POSTED);
        run("r-rev", "PR-2026-03", 3, 2026, PayrollRun.PayrollStatus.REVERSED);
        run("r-2025", "PR-2025-12", 12, 2025, PayrollRun.PayrollStatus.POSTED);
        item("r-jan", e.getId(), "EMP-001", "50000", "5000", "1080", "1375", "75", "8030", "41970");
        item("r-feb", e.getId(), "EMP-001", "60000", "7000", "1080", "1650", "90", "9820", "50180");
        item("r-rev", e.getId(), "EMP-001", "60000", "7000", "1080", "1650", "90", "9820", "50180");
        item("r-2025", e.getId(), "EMP-001", "45000", "3000", "1080", "1238", "68", "5386", "39614");
        item("r-jan", "other-emp", "EMP-002", "30000", "2000", "1080", "825", "45", "3950", "26050");

        PayrollHistoryService service = new PayrollHistoryService();
        PayrollHistoryService.YtdTotals ytd = service.ytdTotals(e.getId(), 2026);
        assertEquals(2, ytd.payslipCount());
        assertEquals(0, ytd.gross().compareTo(CurrencyConfig.money("110000")));
        assertEquals(0, ytd.paye().compareTo(CurrencyConfig.money("12000")));
        assertEquals(0, ytd.nssf().compareTo(CurrencyConfig.money("2160")));
        assertEquals(0, ytd.shif().compareTo(CurrencyConfig.money("3025")));
        assertEquals(0, ytd.ahl().compareTo(CurrencyConfig.money("165")));
        assertEquals(0, ytd.otherDeductions().compareTo(CurrencyConfig.money("500")));
        assertEquals(0, ytd.totalDeductions().compareTo(CurrencyConfig.money("17850")));
        assertEquals(0, ytd.netPaid().compareTo(CurrencyConfig.money("92150")));

        PayrollHistoryService.YtdTotals prior = service.ytdTotals(e.getId(), 2025);
        assertEquals(1, prior.payslipCount());
        assertEquals(0, prior.netPaid().compareTo(CurrencyConfig.money("39614")));

        PayrollHistoryService.YtdTotals empty = service.ytdTotals(e.getId(), 2020);
        assertTrue(empty.isEmpty());
        assertEquals(0, empty.netPaid().compareTo(CurrencyConfig.zero()));
    }

    @Test
    @DisplayName("bank remittance is blocked listing every employee missing bank details")
    void remittanceBlockedWhenBankDetailsMissing() {
        Employee ok = employee("EMP-001", "John", "Equity", "Bungoma", "0123456789");
        Employee noAcc = employee("EMP-002", "Mary", "KCB", "Nairobi", "   ");
        Employee noBank = employee("EMP-003", "Peter", "", "", "");
        run("r1", "PR-2026-01", 1, 2026, PayrollRun.PayrollStatus.POSTED);
        item("r1", ok.getId(), "EMP-001", "50000", "5000", "1080", "1375", "75", "7530", "42470");
        item("r1", noAcc.getId(), "EMP-002", "40000", "3000", "1080", "1100", "60", "5240", "34760");
        item("r1", noBank.getId(), "EMP-003", "35000", "2500", "1080", "963", "53", "4596", "30404");

        PayrollService service = new PayrollService();
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> service.generateBankRemittance("r1"));
        String msg = ex.getMessage();
        assertTrue(msg.contains("Bank remittance blocked"), msg);
        assertTrue(msg.contains("2 employee(s)"), msg);
        assertTrue(msg.contains("EMP-002") && msg.contains("account number"), msg);
        assertTrue(msg.contains("EMP-003") && msg.contains("bank name") && msg.contains("bank branch"), msg);
        assertFalse(msg.contains("EMP-001"), "Complete employee must not be listed: " + msg);
    }

    @Test
    @DisplayName("bank remittance succeeds when every employee has bank details")
    void remittanceSucceedsWithCompleteBankDetails() {
        Employee ok = employee("EMP-001", "John", "Equity", "Bungoma", "0123456789");
        run("r1", "PR-2026-01", 1, 2026, PayrollRun.PayrollStatus.POSTED);
        item("r1", ok.getId(), "EMP-001", "50000", "5000", "1080", "1375", "75", "7530", "42470");

        String csv = new PayrollService().generateBankRemittance("r1");
        assertTrue(csv.contains("Employee Number,Employee Name,Bank Name,Bank Branch,Account Number,Net Pay"));
        assertTrue(csv.contains("EMP-001,Emp EMP-001,Equity,Bungoma,0123456789,42470.00"), csv);
    }
}
