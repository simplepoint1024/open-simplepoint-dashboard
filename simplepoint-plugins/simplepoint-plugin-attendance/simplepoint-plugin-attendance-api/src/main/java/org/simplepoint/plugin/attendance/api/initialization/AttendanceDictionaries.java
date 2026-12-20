package org.simplepoint.plugin.attendance.api.initialization;

import java.util.List;
import org.simplepoint.platform.dictionary.DictionaryContribution;
import org.simplepoint.platform.dictionary.DictionaryDeclaration;
import org.simplepoint.platform.dictionary.DictionaryDefinitions;
import org.simplepoint.platform.dictionary.DictionaryItemDeclaration;
import org.simplepoint.plugin.attendance.api.constants.AttendanceDictionaryCodes;

/** Authoritative domain dictionary metadata for the attendance module. */
public final class AttendanceDictionaries implements DictionaryDefinitions {

  private static final DictionaryContribution DECLARATION =
      new DictionaryContribution(
          "attendance",
          "attendance-domain-dictionaries",
          "1",
          390,
          List.of(
              new DictionaryDeclaration(
                  AttendanceDictionaryCodes.SHIFT_TYPE,
                  "班次类型",
                  "考勤班次的工时与打卡模式分类",
                  150,
                  List.of(
                      item("FIXED", "固定班次", "attendance.shiftType.FIXED", 10),
                      item("FLEXIBLE", "弹性班次", "attendance.shiftType.FLEXIBLE", 20),
                      item("OVERNIGHT", "跨天班次", "attendance.shiftType.OVERNIGHT", 30))),
              new DictionaryDeclaration(
                  AttendanceDictionaryCodes.SCHEDULING_MODE,
                  "排班模式",
                  "考勤组的排班策略分类",
                  151,
                  List.of(
                      item("FIXED", "固定排班", "attendance.schedulingMode.FIXED", 10),
                      item("ROSTER", "排班制", "attendance.schedulingMode.ROSTER", 20))),
              new DictionaryDeclaration(
                  AttendanceDictionaryCodes.DAILY_STATUS,
                  "日考勤状态",
                  "每日考勤台账的服务端结算状态",
                  152,
                  List.of(
                      item("NORMAL", "正常", "attendance.dailyStatus.NORMAL", 10),
                      item("LATE", "迟到", "attendance.dailyStatus.LATE", 20),
                      item("EARLY_LEAVE", "早退", "attendance.dailyStatus.EARLY_LEAVE", 30),
                      item("LATE_AND_EARLY", "迟到且早退", "attendance.dailyStatus.LATE_AND_EARLY", 40),
                      item("MISSING_IN", "缺上班卡", "attendance.dailyStatus.MISSING_IN", 50),
                      item("MISSING_OUT", "缺下班卡", "attendance.dailyStatus.MISSING_OUT", 60),
                      item("ABSENT", "旷工", "attendance.dailyStatus.ABSENT", 70),
                      item("LEAVE", "请假", "attendance.dailyStatus.LEAVE", 80),
                      item("BUSINESS_TRIP", "出差", "attendance.dailyStatus.BUSINESS_TRIP", 90),
                      item("FIELD_WORK", "外勤", "attendance.dailyStatus.FIELD_WORK", 100),
                      item("REST", "休息", "attendance.dailyStatus.REST", 110),
                      item("OVERTIME", "加班", "attendance.dailyStatus.OVERTIME", 120))),
              new DictionaryDeclaration(
                  AttendanceDictionaryCodes.PUNCH_TYPE,
                  "打卡方向",
                  "上下班打卡方向类型",
                  153,
                  List.of(
                      item("CHECK_IN", "上班打卡", "attendance.punchType.CHECK_IN", 10),
                      item("CHECK_OUT", "下班打卡", "attendance.punchType.CHECK_OUT", 20))),
              new DictionaryDeclaration(
                  AttendanceDictionaryCodes.PUNCH_STATUS,
                  "打卡核验状态",
                  "单次考勤打卡记录的核验结果状态",
                  154,
                  List.of(
                      item("NORMAL", "正常", "attendance.punchStatus.NORMAL", 10),
                      item("LATE", "迟到", "attendance.punchStatus.LATE", 20),
                      item("EARLY_LEAVE", "早退", "attendance.punchStatus.EARLY_LEAVE", 30),
                      item("OUTSIDE_FIELD", "外勤打卡", "attendance.punchStatus.OUTSIDE_FIELD", 40),
                      item("SUSPECTED_MOCK", "疑似虚拟定位", "attendance.punchStatus.SUSPECTED_MOCK", 50))),
              new DictionaryDeclaration(
                  AttendanceDictionaryCodes.LEAVE_TYPE,
                  "请假类型",
                  "考勤请假调整的假期分类",
                  155,
                  List.of(
                      item("ANNUAL", "年假", "attendance.leaveType.ANNUAL", 10),
                      item("SICK", "病假", "attendance.leaveType.SICK", 20),
                      item("PERSONAL", "事假", "attendance.leaveType.PERSONAL", 30),
                      item("MARRIAGE", "婚假", "attendance.leaveType.MARRIAGE", 40),
                      item("MATERNITY", "产假", "attendance.leaveType.MATERNITY", 50),
                      item("COMPENSATORY", "调休", "attendance.leaveType.COMPENSATORY", 60)))));

  /** Public metadata constructor for module planning. */
  public AttendanceDictionaries() {}

  @Override
  public DictionaryContribution declaration() {
    return DECLARATION;
  }

  private static DictionaryItemDeclaration item(
      final String value, final String name, final String i18nKey, final int sort) {
    return new DictionaryItemDeclaration(value, name, i18nKey, name, sort);
  }
}
