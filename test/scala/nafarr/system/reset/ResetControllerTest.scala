// SPDX-FileCopyrightText: 2026 aesc silicon
//
// SPDX-License-Identifier: CERN-OHL-W-2.0

package nafarr.system.reset

import org.scalatest.funsuite.AnyFunSuite

import spinal.sim._
import spinal.core._
import spinal.core.sim._
import spinal.lib._
import spinal.lib.bus.misc._
import spinal.lib.bus.amba3.apb.{Apb3, Apb3Config}
import spinal.lib.bus.amba3.apb.sim.Apb3Driver

import nafarr.CheckTester._
import nafarr.IpIdentification
import nafarr.IpIdentificationTest
import nafarr.SimTest

case class DummyResetController(
    parameter: ResetControllerCtrl.Parameter,
    busConfig: Apb3Config = Apb3Config(12, 32)
) extends Component {
  val io = new Bundle {
    val bus = slave(Apb3(busConfig))
    val mainClock = in(Bool())
    val mainReset = in(Bool())
    val trigger = in(UInt(parameter.domains.length bits))
    val resets = out(UInt(parameter.domains.length bits))
  }

  val controller = Apb3ResetController(parameter, busConfig)
  val core = ResetControllerCtrl.DummyResetController(parameter)

  controller.io.bus <> io.bus
  core.io.mainReset := io.mainReset
  core.io.mainClock := io.mainClock
  controller.io.config <> core.io.config
  core.io.trigger := io.trigger

  io.resets := core.io.resets

  def idCtrl = controller.idCtrl
}

case class GeneratorResetController(
    parameter: ResetControllerCtrl.Parameter,
    busConfig: Apb3Config = Apb3Config(12, 32)
) extends Component {
  val io = new Bundle {
    val bus = slave(Apb3(busConfig))
    val mainClock = in(Bool())
    val trigger = in(UInt(parameter.domains.length bits))
    val resets = out(UInt(parameter.domains.length bits))
  }

  val controller = Apb3ResetController(parameter, busConfig)
  val core = ResetControllerCtrl.GeneratorResetController(parameter)

  controller.io.bus <> io.bus
  core.io.mainReset := False
  core.io.mainClock := io.mainClock
  controller.io.config <> core.io.config
  core.io.trigger := io.trigger

  io.resets := core.io.resets

  def idCtrl = controller.idCtrl
}

class ResetControllerTest extends AnyFunSuite {
  test("Apb3ResetControllerParameters") {
    generationShouldPass(
      Apb3ResetController(
        ResetControllerCtrl.Parameter(
          List(
            ResetParameter("a", 1)
          )
        )
      )
    )
    generationShouldPass(
      Apb3ResetController(
        ResetControllerCtrl.Parameter(
          List(
            ResetParameter("a", 1),
            ResetParameter("b", 1)
          )
        )
      )
    )
    generationShouldFail(
      Apb3ResetController(
        ResetControllerCtrl.Parameter(
          List(
            ResetParameter("a", 0)
          )
        )
      )
    )
    generationShouldFail(
      Apb3ResetController(
        ResetControllerCtrl.Parameter(
          List(
            ResetParameter("a", 1),
            ResetParameter("b", 0)
          )
        )
      )
    )
    generationShouldFail(
      Apb3ResetController(
        ResetControllerCtrl.Parameter(
          List(
          )
        )
      )
    )
    generationShouldFail(
      Apb3ResetController(
        ResetControllerCtrl.Parameter(
          List.tabulate(33)(i => ResetParameter(s"d$i", 1))
        )
      )
    )
  }

  test("TileLinkResetControllerParameters") {
    generationShouldPass(
      TileLinkResetController(
        ResetControllerCtrl.Parameter(
          List(
            ResetParameter("a", 1)
          )
        )
      )
    )
    generationShouldPass(
      TileLinkResetController(
        ResetControllerCtrl.Parameter(
          List(
            ResetParameter("a", 1),
            ResetParameter("b", 1)
          )
        )
      )
    )
    generationShouldFail(
      TileLinkResetController(
        ResetControllerCtrl.Parameter(
          List(
            ResetParameter("a", 0)
          )
        )
      )
    )
    generationShouldFail(
      TileLinkResetController(
        ResetControllerCtrl.Parameter(
          List(
            ResetParameter("a", 1),
            ResetParameter("b", 0)
          )
        )
      )
    )
    generationShouldFail(
      TileLinkResetController(
        ResetControllerCtrl.Parameter(
          List(
          )
        )
      )
    )
    generationShouldFail(
      TileLinkResetController(
        ResetControllerCtrl.Parameter(
          List.tabulate(33)(i => ResetParameter(s"d$i", 1))
        )
      )
    )
  }

  test("WishboneResetControllerParameters") {
    generationShouldPass(
      WishboneResetController(
        ResetControllerCtrl.Parameter(
          List(
            ResetParameter("a", 1)
          )
        )
      )
    )
    generationShouldPass(
      WishboneResetController(
        ResetControllerCtrl.Parameter(
          List(
            ResetParameter("a", 1),
            ResetParameter("b", 1)
          )
        )
      )
    )
    generationShouldFail(
      WishboneResetController(
        ResetControllerCtrl.Parameter(
          List(
            ResetParameter("a", 0)
          )
        )
      )
    )
    generationShouldFail(
      WishboneResetController(
        ResetControllerCtrl.Parameter(
          List(
            ResetParameter("a", 1),
            ResetParameter("b", 0)
          )
        )
      )
    )
    generationShouldFail(
      WishboneResetController(
        ResetControllerCtrl.Parameter(
          List(
          )
        )
      )
    )
    generationShouldFail(
      WishboneResetController(
        ResetControllerCtrl.Parameter(
          List.tabulate(33)(i => ResetParameter(s"d$i", 1))
        )
      )
    )
  }

  private def initBase(
      bus: Apb3,
      cd: ClockDomain,
      idCtrlLength: BigInt
  ): (Apb3Driver, ResetControllerCtrl.Regs) = {
    val apb = new Apb3Driver(bus, cd)
    val regs = ResetControllerCtrl.Regs(idCtrlLength)
    cd.waitFallingEdge()
    (apb, regs)
  }

  def init(dut: DummyResetController): (Apb3Driver, ResetControllerCtrl.Regs) = {
    dut.clockDomain.forkStimulus(10 * 1000)
    fork {
      dut.io.mainClock #= false
      sleep(10)
      while (true) {
        dut.io.mainClock #= true
        dut.clockDomain.clockToggle()
        sleep(5)
        dut.io.mainClock #= false
        dut.clockDomain.clockToggle()
        sleep(5)
      }
    }
    dut.io.mainReset #= false
    dut.io.trigger #= BigInt("0", 16)
    initBase(dut.io.bus, dut.clockDomain, dut.idCtrl.length)
  }

  def init(dut: GeneratorResetController): (Apb3Driver, ResetControllerCtrl.Regs) = {
    dut.clockDomain.forkStimulus(10 * 1000)
    fork {
      dut.io.mainClock #= false
      sleep(10)
      while (true) {
        dut.io.mainClock #= true
        dut.clockDomain.clockToggle()
        sleep(5)
        dut.io.mainClock #= false
        dut.clockDomain.clockToggle()
        sleep(5)
      }
    }
    dut.io.trigger #= BigInt("0", 16)
    initBase(dut.io.bus, dut.clockDomain, dut.idCtrl.length)
  }

  /*
   * Request a software reset of mask and poll status until it is idle. Status must report
   * the request right after the acknowledge, the domains must have entered reset and must be
   * released once status is idle.
   */
  private def checkStatus(
      apb: Apb3Driver,
      regs: ResetControllerCtrl.Regs,
      cd: ClockDomain,
      resets: () => BigInt,
      mask: BigInt
  ): Unit = {
    var seenReset = false
    val monitor = fork {
      while (true) {
        cd.waitSampling()
        if ((resets() & mask) != mask) {
          seenReset = true
        }
      }
    }

    apb.write(regs.trigger, mask)
    apb.write(regs.acknowledge, BigInt(0))
    assert((apb.read(regs.status) & mask) == mask, "Status must report the request")

    var polls = 0
    while ((apb.read(regs.status) & mask) != 0) {
      polls += 1
      assert(polls < 200, "Status did not return to idle")
    }
    monitor.terminate()

    assert(seenReset, "Requested domains never entered reset")
    SimTest.checkPins(resets() & mask, mask, "Domains must be released when status is idle")
  }

  private def statusTests(
      apb: Apb3Driver,
      regs: ResetControllerCtrl.Regs,
      cd: ClockDomain,
      resets: () => BigInt
  ): Unit = {
    /* Wait until all domains are released after power-on */
    cd.waitFallingEdge(40)
    SimTest.readField(apb, regs.status, 2, 0, 0, "Status after power-on")

    checkStatus(apb, regs, cd, resets, BigInt("1", 16))
    checkStatus(apb, regs, cd, resets, BigInt("4", 16))
    checkStatus(apb, regs, cd, resets, BigInt("6", 16))

    /* Retrigger domain a while it is still in reset */
    apb.write(regs.trigger, BigInt("1", 16))
    apb.write(regs.acknowledge, BigInt(0))
    cd.waitFallingEdge(6)
    checkStatus(apb, regs, cd, resets, BigInt("1", 16))

    SimTest.readField(apb, regs.status, 2, 0, 0, "Status after requests")
  }

  test("DummyResetController") {
    val compiled = SimConfig.withWave.addSimulatorFlag("--x-initial 0").compile {
      val cd = ClockDomain.current.copy(frequency = FixedFrequency(100 MHz))
      val area = new ClockingArea(cd) {
        val dut = DummyResetController(
          ResetControllerCtrl.Parameter(
            List(
              ResetParameter("a", 8),
              ResetParameter("b", 16),
              ResetParameter("c", 32)
            )
          )
        )
      }
      area.dut
    }

    compiled.doSim("registerMap") { dut =>
      val (apb, regs) = init(dut)

      /* Check IP identification */
      IpIdentificationTest.V0.checkApi(apb, IpIdentification.Ids.Reset)
      IpIdentificationTest.V0.checkVersion(apb, 1, 1, 0)

      /* Read domains */
      SimTest.readField(apb, regs.domains, 7, 0, 3, "Reset domains")
    }

    compiled.doSim("status") { dut =>
      val (apb, regs) = init(dut)
      dut.io.mainReset #= true
      statusTests(apb, regs, dut.clockDomain, () => dut.io.resets.toBigInt)
    }

    compiled.doSim("delay") { dut =>
      val (apb, regs) = init(dut)

      for (_ <- 0 until 8) {
        dut.clockDomain.waitFallingEdge()
        SimTest.checkPins(dut.io.resets.toBigInt, BigInt("0", 16), "Found non-active reset")
      }

      dut.io.mainReset #= true

      for (_ <- 0 until 8 - 1) {
        dut.clockDomain.waitFallingEdge()
        SimTest.checkPins(dut.io.resets.toBigInt, BigInt("0", 16), "Found non-active reset")
      }

      dut.clockDomain.waitFallingEdge()
      SimTest.checkPins(dut.io.resets.toBigInt, BigInt("1", 16), "Only domain a should be active")

      for (_ <- 0 until 8 - 1) {
        dut.clockDomain.waitFallingEdge()
        SimTest.checkPins(dut.io.resets.toBigInt, BigInt("1", 16), "Only domain a should be active")
      }

      dut.clockDomain.waitFallingEdge()
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("3", 16),
        "Only domain a, b should be active"
      )

      for (_ <- 0 until 16 - 1) {
        dut.clockDomain.waitFallingEdge()
        SimTest.checkPins(
          dut.io.resets.toBigInt,
          BigInt("3", 16),
          "Only domain a, b should be active"
        )
      }

      dut.clockDomain.waitFallingEdge()
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      dut.clockDomain.waitFallingEdge(20)
    }

    compiled.doSim("trigger domain a") { dut =>
      val (apb, regs) = init(dut)

      for (_ <- 0 until 8) {
        dut.clockDomain.waitFallingEdge()
        SimTest.checkPins(dut.io.resets.toBigInt, BigInt("0", 16), "Found non-active reset")
      }

      dut.io.mainReset #= true

      dut.clockDomain.waitFallingEdge(36)

      dut.clockDomain.waitFallingEdge()
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      apb.write(regs.trigger, BigInt("00000001", 16))
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )
      apb.write(regs.acknowledge, BigInt("00000000", 16))
      dut.clockDomain.waitFallingEdge(3)

      for (_ <- 0 until 8 - 1) {
        dut.clockDomain.waitFallingEdge()
        SimTest.checkPins(
          dut.io.resets.toBigInt,
          BigInt("6", 16),
          "Only domain b, c should be active"
        )
      }

      dut.clockDomain.waitFallingEdge(10)
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      // External triggers
      dut.clockDomain.waitFallingEdge(10)
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      dut.io.trigger #= BigInt("1", 16)
      dut.clockDomain.waitFallingEdge()
      dut.io.trigger #= BigInt("0", 16)
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )
      dut.clockDomain.waitFallingEdge(2)

      for (_ <- 0 until 8 - 1) {
        dut.clockDomain.waitFallingEdge()
        SimTest.checkPins(
          dut.io.resets.toBigInt,
          BigInt("6", 16),
          "Only domain b, c should be active"
        )
      }

      dut.clockDomain.waitFallingEdge()
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      // Disable triggers
      apb.write(regs.enable, BigInt("00000000", 16))
      dut.clockDomain.waitFallingEdge(10)
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      dut.io.trigger #= BigInt("1", 16)
      dut.clockDomain.waitFallingEdge()
      dut.io.trigger #= BigInt("0", 16)
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )
      dut.clockDomain.waitFallingEdge(3)

      for (_ <- 0 until 8 - 1) {
        dut.clockDomain.waitFallingEdge()
        SimTest.checkPins(
          dut.io.resets.toBigInt,
          BigInt("7", 16),
          "Only domain a, b, c should be active"
        )
      }

      dut.clockDomain.waitFallingEdge()
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      dut.clockDomain.waitFallingEdge(10)
    }

    compiled.doSim("trigger domain b") { dut =>
      val (apb, regs) = init(dut)

      for (_ <- 0 until 8) {
        dut.clockDomain.waitFallingEdge()
        SimTest.checkPins(dut.io.resets.toBigInt, BigInt("0", 16), "Found non-active reset")
      }

      dut.io.mainReset #= true

      dut.clockDomain.waitFallingEdge(36)

      dut.clockDomain.waitFallingEdge()
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      apb.write(regs.trigger, BigInt("00000002", 16))
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )
      apb.write(regs.acknowledge, BigInt("00000000", 16))
      dut.clockDomain.waitFallingEdge(3)

      for (_ <- 0 until 16 - 1) {
        dut.clockDomain.waitFallingEdge()
        SimTest.checkPins(
          dut.io.resets.toBigInt,
          BigInt("5", 16),
          "Only domain a, c should be active"
        )
      }

      dut.clockDomain.waitFallingEdge(10)
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      // External triggers
      dut.clockDomain.waitFallingEdge(10)
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      dut.io.trigger #= BigInt("2", 16)
      dut.clockDomain.waitFallingEdge()
      dut.io.trigger #= BigInt("0", 16)
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )
      dut.clockDomain.waitFallingEdge(2)

      for (_ <- 0 until 16 - 1) {
        dut.clockDomain.waitFallingEdge()
        SimTest.checkPins(
          dut.io.resets.toBigInt,
          BigInt("5", 16),
          "Only domain a, c should be active"
        )
      }

      dut.clockDomain.waitFallingEdge()
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      // Disable triggers
      apb.write(regs.enable, BigInt("00000000", 16))
      dut.clockDomain.waitFallingEdge(10)
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      dut.io.trigger #= BigInt("2", 16)
      dut.clockDomain.waitFallingEdge()
      dut.io.trigger #= BigInt("0", 16)
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )
      dut.clockDomain.waitFallingEdge(3)

      for (_ <- 0 until 16 - 1) {
        dut.clockDomain.waitFallingEdge()
        SimTest.checkPins(
          dut.io.resets.toBigInt,
          BigInt("7", 16),
          "Only domain a, b, c should be active"
        )
      }

      dut.clockDomain.waitFallingEdge()
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      dut.clockDomain.waitFallingEdge(10)
    }

    compiled.doSim("trigger domain c") { dut =>
      val (apb, regs) = init(dut)

      for (_ <- 0 until 8) {
        dut.clockDomain.waitFallingEdge()
        SimTest.checkPins(dut.io.resets.toBigInt, BigInt("0", 16), "Found non-active reset")
      }

      dut.io.mainReset #= true

      dut.clockDomain.waitFallingEdge(36)

      dut.clockDomain.waitFallingEdge()
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      apb.write(regs.trigger, BigInt("00000004", 16))
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )
      apb.write(regs.acknowledge, BigInt("00000000", 16))
      dut.clockDomain.waitFallingEdge(3)

      for (_ <- 0 until 32 - 1) {
        dut.clockDomain.waitFallingEdge()
        SimTest.checkPins(
          dut.io.resets.toBigInt,
          BigInt("3", 16),
          "Only domain a, b should be active"
        )
      }

      dut.clockDomain.waitFallingEdge(10)
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      // External triggers
      dut.clockDomain.waitFallingEdge(10)
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      dut.io.trigger #= BigInt("4", 16)
      dut.clockDomain.waitFallingEdge()
      dut.io.trigger #= BigInt("0", 16)
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )
      dut.clockDomain.waitFallingEdge(2)

      for (_ <- 0 until 32 - 1) {
        dut.clockDomain.waitFallingEdge()
        SimTest.checkPins(
          dut.io.resets.toBigInt,
          BigInt("3", 16),
          "Only domain a, b should be active"
        )
      }

      dut.clockDomain.waitFallingEdge()
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      // Disable triggers
      apb.write(regs.enable, BigInt("00000000", 16))
      dut.clockDomain.waitFallingEdge(10)
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      dut.io.trigger #= BigInt("4", 16)
      dut.clockDomain.waitFallingEdge()
      dut.io.trigger #= BigInt("0", 16)
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )
      dut.clockDomain.waitFallingEdge(3)

      for (_ <- 0 until 32 - 1) {
        dut.clockDomain.waitFallingEdge()
        SimTest.checkPins(
          dut.io.resets.toBigInt,
          BigInt("7", 16),
          "Only domain a, b, c should be active"
        )
      }

      dut.clockDomain.waitFallingEdge()
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      dut.clockDomain.waitFallingEdge(10)
    }
  }

  test("GeneratorResetController") {
    val compiled = SimConfig.withWave.addSimulatorFlag("--x-initial 0").compile {
      val cd = ClockDomain.current.copy(frequency = FixedFrequency(100 MHz))
      val area = new ClockingArea(cd) {
        val dut = GeneratorResetController(
          ResetControllerCtrl.Parameter(
            List(
              ResetParameter("a", 8),
              ResetParameter("b", 16),
              ResetParameter("c", 32)
            )
          )
        )
      }
      area.dut
    }

    compiled.doSim("registerMap") { dut =>
      val (apb, regs) = init(dut)

      /* Check IP identification */
      IpIdentificationTest.V0.checkApi(apb, IpIdentification.Ids.Reset)
      IpIdentificationTest.V0.checkVersion(apb, 1, 1, 0)

      /* Read domains */
      SimTest.readField(apb, regs.domains, 7, 0, 3, "Reset domains")
    }

    compiled.doSim("status") { dut =>
      val (apb, regs) = init(dut)
      statusTests(apb, regs, dut.clockDomain, () => dut.io.resets.toBigInt)
    }

    compiled.doSim("delay") { dut =>
      val (apb, regs) = init(dut)

      for (_ <- 0 until 8 - 1 - 1) {
        dut.clockDomain.waitFallingEdge()
        SimTest.checkPins(dut.io.resets.toBigInt, BigInt("0", 16), "Found non-active reset")
      }

      dut.clockDomain.waitFallingEdge()
      SimTest.checkPins(dut.io.resets.toBigInt, BigInt("1", 16), "Only domain a should be active")

      for (_ <- 0 until 8 - 1) {
        dut.clockDomain.waitFallingEdge()
        SimTest.checkPins(dut.io.resets.toBigInt, BigInt("1", 16), "Only domain a should be active")
      }

      dut.clockDomain.waitFallingEdge()
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("3", 16),
        "Only domain a, b should be active"
      )

      for (_ <- 0 until 16 - 1) {
        dut.clockDomain.waitFallingEdge()
        SimTest.checkPins(
          dut.io.resets.toBigInt,
          BigInt("3", 16),
          "Only domain a, b should be active"
        )
      }

      dut.clockDomain.waitFallingEdge()
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      dut.clockDomain.waitFallingEdge(20)
    }

    compiled.doSim("trigger domain a") { dut =>
      val (apb, regs) = init(dut)

      dut.clockDomain.waitFallingEdge(36)

      dut.clockDomain.waitFallingEdge()
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      apb.write(regs.trigger, BigInt("00000001", 16))
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )
      apb.write(regs.acknowledge, BigInt("00000000", 16))
      dut.clockDomain.waitFallingEdge(3)

      for (_ <- 0 until 8 - 1) {
        dut.clockDomain.waitFallingEdge()
        SimTest.checkPins(
          dut.io.resets.toBigInt,
          BigInt("6", 16),
          "Only domain b, c should be active"
        )
      }

      dut.clockDomain.waitFallingEdge(10)
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      // External triggers
      dut.clockDomain.waitFallingEdge(10)
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      dut.io.trigger #= BigInt("1", 16)
      dut.clockDomain.waitFallingEdge()
      dut.io.trigger #= BigInt("0", 16)
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )
      dut.clockDomain.waitFallingEdge(2)

      for (_ <- 0 until 8 - 1) {
        dut.clockDomain.waitFallingEdge()
        SimTest.checkPins(
          dut.io.resets.toBigInt,
          BigInt("6", 16),
          "Only domain b, c should be active"
        )
      }

      dut.clockDomain.waitFallingEdge()
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      // Disable triggers
      apb.write(regs.enable, BigInt("00000000", 16))
      dut.clockDomain.waitFallingEdge(10)
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      dut.io.trigger #= BigInt("1", 16)
      dut.clockDomain.waitFallingEdge()
      dut.io.trigger #= BigInt("0", 16)
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )
      dut.clockDomain.waitFallingEdge(3)

      for (_ <- 0 until 8 - 1) {
        dut.clockDomain.waitFallingEdge()
        SimTest.checkPins(
          dut.io.resets.toBigInt,
          BigInt("7", 16),
          "Only domain a, b, c should be active"
        )
      }

      dut.clockDomain.waitFallingEdge()
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      dut.clockDomain.waitFallingEdge(10)
    }

    compiled.doSim("trigger domain b") { dut =>
      val (apb, regs) = init(dut)

      dut.clockDomain.waitFallingEdge(36)

      dut.clockDomain.waitFallingEdge()
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      apb.write(regs.trigger, BigInt("00000002", 16))
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )
      apb.write(regs.acknowledge, BigInt("00000000", 16))
      dut.clockDomain.waitFallingEdge(3)

      for (_ <- 0 until 16 - 1) {
        dut.clockDomain.waitFallingEdge()
        SimTest.checkPins(
          dut.io.resets.toBigInt,
          BigInt("5", 16),
          "Only domain a, c should be active"
        )
      }

      dut.clockDomain.waitFallingEdge(10)
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      // External triggers
      dut.clockDomain.waitFallingEdge(10)
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      dut.io.trigger #= BigInt("2", 16)
      dut.clockDomain.waitFallingEdge()
      dut.io.trigger #= BigInt("0", 16)
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )
      dut.clockDomain.waitFallingEdge(2)

      for (_ <- 0 until 16 - 1) {
        dut.clockDomain.waitFallingEdge()
        SimTest.checkPins(
          dut.io.resets.toBigInt,
          BigInt("5", 16),
          "Only domain a, c should be active"
        )
      }

      dut.clockDomain.waitFallingEdge()
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      // Disable triggers
      apb.write(regs.enable, BigInt("00000000", 16))
      dut.clockDomain.waitFallingEdge(10)
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      dut.io.trigger #= BigInt("2", 16)
      dut.clockDomain.waitFallingEdge()
      dut.io.trigger #= BigInt("0", 16)
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )
      dut.clockDomain.waitFallingEdge(3)

      for (_ <- 0 until 16 - 1) {
        dut.clockDomain.waitFallingEdge()
        SimTest.checkPins(
          dut.io.resets.toBigInt,
          BigInt("7", 16),
          "Only domain a, b, c should be active"
        )
      }

      dut.clockDomain.waitFallingEdge()
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      dut.clockDomain.waitFallingEdge(10)
    }

    compiled.doSim("trigger domain c") { dut =>
      val (apb, regs) = init(dut)

      dut.clockDomain.waitFallingEdge(36)

      dut.clockDomain.waitFallingEdge()
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      apb.write(regs.trigger, BigInt("00000004", 16))
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )
      apb.write(regs.acknowledge, BigInt("00000000", 16))
      dut.clockDomain.waitFallingEdge(3)

      for (_ <- 0 until 32 - 1) {
        dut.clockDomain.waitFallingEdge()
        SimTest.checkPins(
          dut.io.resets.toBigInt,
          BigInt("3", 16),
          "Only domain a, b should be active"
        )
      }

      dut.clockDomain.waitFallingEdge(10)
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      // External triggers
      dut.clockDomain.waitFallingEdge(10)
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      dut.io.trigger #= BigInt("4", 16)
      dut.clockDomain.waitFallingEdge()
      dut.io.trigger #= BigInt("0", 16)
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )
      dut.clockDomain.waitFallingEdge(2)

      for (_ <- 0 until 32 - 1) {
        dut.clockDomain.waitFallingEdge()
        SimTest.checkPins(
          dut.io.resets.toBigInt,
          BigInt("3", 16),
          "Only domain a, b should be active"
        )
      }

      dut.clockDomain.waitFallingEdge()
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      // Disable triggers
      apb.write(regs.enable, BigInt("00000000", 16))
      dut.clockDomain.waitFallingEdge(10)
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      dut.io.trigger #= BigInt("4", 16)
      dut.clockDomain.waitFallingEdge()
      dut.io.trigger #= BigInt("0", 16)
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )
      dut.clockDomain.waitFallingEdge(3)

      for (_ <- 0 until 32 - 1) {
        dut.clockDomain.waitFallingEdge()
        SimTest.checkPins(
          dut.io.resets.toBigInt,
          BigInt("7", 16),
          "Only domain a, b, c should be active"
        )
      }

      dut.clockDomain.waitFallingEdge()
      SimTest.checkPins(
        dut.io.resets.toBigInt,
        BigInt("7", 16),
        "Only domain a, b, c should be active"
      )

      dut.clockDomain.waitFallingEdge(10)
    }
  }

}
