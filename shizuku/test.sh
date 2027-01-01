#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p build/tests
javac -encoding UTF-8 --release 8 -d build/tests \
  app/src/main/java/io/local/rootward/analysis/TemperatureReading.java \
  app/src/main/java/io/local/rootward/shizuku/{ChargePhase,ChargeBehaviour,SystemBattery,SupplyReport,NativeLimits,UsageWindow,HardwareCruise}.java \
  tests/{ChargePhaseTest,ChargeBehaviourTest,SupplyReportTest,NativeLimitsTest,UsageWindowTest,HardwareCruiseTest}.java
java -cp build/tests io.local.rootward.shizuku.ChargePhaseTest
java -cp build/tests io.local.rootward.shizuku.ChargeBehaviourTest
java -cp build/tests io.local.rootward.shizuku.SupplyReportTest
java -cp build/tests io.local.rootward.shizuku.HardwareCruiseTest
java -cp build/tests io.local.rootward.shizuku.NativeLimitsTest

java -cp build/tests io.local.rootward.shizuku.UsageWindowTest

javac -encoding UTF-8 --release 8 -cp build/tests -d build/tests \
  app/src/main/java/io/local/rootward/shizuku/{ThresholdPace,BatteryAnalysis}.java tests/BatteryAnalysisTest.java
java -cp build/tests io.local.rootward.shizuku.BatteryAnalysisTest

javac -encoding UTF-8 --release 8 -cp build/tests -d build/tests \
  app/src/main/java/io/local/rootward/shizuku/BoostWindow.java tests/BoostWindowTest.java
java -cp build/tests io.local.rootward.shizuku.BoostWindowTest
javac -encoding UTF-8 --release 8 -d build/tests \
  app/src/main/java/io/local/rootward/shizuku/PowerCareReport.java tests/PowerCareReportTest.java
java -cp build/tests io.local.rootward.shizuku.PowerCareReportTest

javac -encoding UTF-8 --release 8 -d build/tests \
  app/src/main/java/io/local/rootward/shizuku/OutletPolicy.java tests/OutletPolicyTest.java
java -cp build/tests io.local.rootward.shizuku.OutletPolicyTest

javac -encoding UTF-8 --release 8 -d build/tests \
  app/src/main/java/io/local/rootward/shizuku/AppBatteryUsage.java tests/AppBatteryUsageTest.java
java -cp build/tests io.local.rootward.shizuku.AppBatteryUsageTest

javac -encoding UTF-8 --release 8 -cp build/tests -d build/tests \
  app/src/main/java/io/local/rootward/shizuku/WeeklyWindow.java tests/WeeklyWindowTest.java
java -cp build/tests io.local.rootward.shizuku.WeeklyWindowTest

javac -encoding UTF-8 --release 8 -cp build/tests -d build/tests \
  app/src/main/java/io/local/rootward/shizuku/CareEvent.java tests/CareEventTest.java
java -cp build/tests io.local.rootward.shizuku.CareEventTest

javac -encoding UTF-8 --release 8 -cp build/tests -d build/tests \
  app/src/main/java/io/local/rootward/shizuku/DepartureTiming.java tests/DepartureTimingTest.java
java -cp build/tests io.local.rootward.shizuku.DepartureTimingTest

javac -encoding UTF-8 --release 8 -cp build/tests -d build/tests \
  app/src/main/java/io/local/rootward/shizuku/{SessionSeries,SessionStats}.java tests/{SessionSeriesTest,SessionStatsTest}.java
java -cp build/tests io.local.rootward.shizuku.SessionSeriesTest
java -cp build/tests io.local.rootward.shizuku.SessionStatsTest

javac -encoding UTF-8 --release 8 -cp build/tests -d build/tests \
  app/src/main/java/io/local/rootward/shizuku/AccessoryTrial.java tests/AccessoryTrialTest.java
java -cp build/tests io.local.rootward.shizuku.AccessoryTrialTest
javac -encoding UTF-8 --release 8 -d build/tests \
  app/src/main/java/io/local/rootward/analysis/CycleReport.java \
  app/src/main/java/io/local/rootward/shizuku/OemPolicy.java tests/CareExtensionsTest.java
java -cp build/tests io.local.rootward.shizuku.CareExtensionsTest

javac -encoding UTF-8 --release 8 -cp build/tests -d build/tests \
  app/src/main/java/io/local/rootward/shizuku/{CareForecast,TrendHistory,ResumeGuard,PlannerDraft}.java \
  tests/{CareForecastTest,TrendHistoryTest,ResumeGuardTest,PlannerDraftTest}.java
java -cp build/tests io.local.rootward.shizuku.CareForecastTest
java -cp build/tests io.local.rootward.shizuku.TrendHistoryTest
java -cp build/tests io.local.rootward.shizuku.ResumeGuardTest
java -cp build/tests io.local.rootward.shizuku.PlannerDraftTest
javac -encoding UTF-8 --release 8 -d build/tests \
  app/src/main/java/io/github/rootleaf/ui/DockGesture.java tests/DockGestureTest.java
java -cp build/tests io.github.rootleaf.ui.DockGestureTest
