// SPDX-FileCopyrightText: 2025 aesc silicon
//
// SPDX-License-Identifier: CERN-OHL-W-2.0

package nafarr.system.reset

import spinal.core._
import spinal.lib._
import spinal.lib.bus.misc.BusSlaveFactory
import scala.collection.mutable.Map

object ResetControllerCtrl {

  object Regs {
    def apply(base: BigInt) = new Regs(base)
  }

  class Regs(base: BigInt) {
    val domains = base + 0x00
    val enable = base + 0x04
    val trigger = base + 0x08
    val acknowledge = base + 0x0c
    val status = base + 0x10
  }

  case class Parameter(domains: List[ResetParameter]) {
    require(domains.length > 0, "At least one domain is required")
    require(domains.length <= 32, "At most 32 domains are supported")
    for (domain <- domains)
      require(domain.delay > 0, s"Delay for reset domain ${domain.name} must at least 1 cycle!")
  }

  case class Config(parameter: Parameter) extends Bundle with IMasterSlave {
    val enable = UInt(parameter.domains.length bits)
    val trigger = UInt(parameter.domains.length bits)
    val acknowledge = Bool
    /* Toggles with every acknowledge */
    val request = Bool
    /* Returns request once the requested domains entered reset */
    val requestDone = Bool
    /* Domains held in reset */
    val active = UInt(parameter.domains.length bits)

    override def asMaster(): Unit = {
      out(enable, trigger, acknowledge, request)
      in(requestDone, active)
    }
  }

  abstract class ResetControllerBase(parameter: Parameter) extends Component {
    addAttribute("keep_hierarchy", "yes")
    val io = new Bundle {
      val mainReset = in(Bool())
      val mainClock = in(Bool())
      val resets = out(UInt(parameter.domains.length bits))
      val trigger = in(UInt(parameter.domains.length bits))
      val config = slave(Config(parameter))
    }

    var resetDict = Map[String, (Bool, Int)]()
    var triggerDict = Map[String, Bool]()
    for ((domain, index) <- parameter.domains.zipWithIndex) {
      resetDict += domain.name -> (io.resets(index), index)
      triggerDict += domain.name -> io.trigger(index)
    }
    def getResetByName(name: String): (Bool, Int) = {
      resetDict.get(name).get
    }
    def triggerByNameWithCond(name: String, cond: Bool) {
      triggerDict.get(name).get.setWhen(cond)
    }
  }

  case class DummyResetController(parameter: Parameter) extends ResetControllerBase(parameter) {
    val resetCtrlClockDomain = ClockDomain(
      clock = io.mainClock,
      reset = io.mainReset,
      config = ClockDomainConfig(resetKind = spinal.core.SYNC, resetActiveLevel = LOW)
    )

    val internalResets = UInt(parameter.domains.length bits)
    val mainResetFanout = io.mainReset #* parameter.domains.length

    val resetCtrl = new ClockingArea(resetCtrlClockDomain) {
      val configAcknowledge = BufferCC(io.config.acknowledge)
      val configTrigger = BufferCC(io.config.trigger)
      val configEnable = BufferCC(io.config.enable)
      val trigger = BufferCC(io.trigger)

      /*
       * Echo the request toggle once the counters restarted; the extra stages
       * cover the acknowledge synchronizer and the registered reset outputs.
       */
      val request = BufferCC(io.config.request, False)
      io.config.requestDone := Delay(request, 3, init = False)

      for (((domain), index) <- parameter.domains.zipWithIndex) {
        val resetDomain = new Area {
          val resetUnbuffered = True
          // Extend external reset with one cycle.
          val locked = RegInit(False)
          val counter = Reg(UInt(log2Up(domain.delay) bits)).init(0)

          when(configAcknowledge && configTrigger(index)) {
            locked := False
          }
          when(configEnable(index) && trigger(index)) {
            locked := False
          }
          when(!locked && counter =/= U(domain.delay - 1)) {
            counter := counter + 1
            resetUnbuffered := False
          }
          when(counter === U(domain.delay - 1)) {
            counter := 0
            locked := True
          }
          internalResets(index) := RegNext(resetUnbuffered)
        }.setName(s"domain_${domain.name}")
      }
    }

    io.resets := internalResets & mainResetFanout.asUInt
    io.config.active := ~io.resets
  }

  case class GeneratorResetController(parameter: Parameter) extends ResetControllerBase(parameter) {
    val resetCtrlClockDomain = ClockDomain(
      clock = io.mainClock,
      config = ClockDomainConfig(
        resetKind = BOOT
      )
    )

    val resetCtrl = new ClockingArea(resetCtrlClockDomain) {
      val configAcknowledge = BufferCC(io.config.acknowledge)
      val configTrigger = BufferCC(io.config.trigger)
      val configEnable = BufferCC(io.config.enable)
      val trigger = BufferCC(io.trigger)

      /*
       * Echo the request toggle once the counters restarted; the extra stages
       * cover the acknowledge synchronizer and the registered reset outputs.
       */
      val request = BufferCC(io.config.request, False)
      io.config.requestDone := Delay(request, 3, init = False)

      for (((domain), index) <- parameter.domains.zipWithIndex) {
        val resetDomain = new Area {
          val resetUnbuffered = True
          val counter = Reg(UInt(log2Up(domain.delay) bits)).init(0)
          when(counter =/= U(domain.delay - 1)) {
            counter := counter + 1
            resetUnbuffered := False
          }
          when(counter === U(domain.delay - 1) && (configEnable(index) && trigger(index))) {
            counter := 0
          }
          when(configAcknowledge && configTrigger(index)) {
            counter := 0
          }
          io.resets(index) := RegNext(resetUnbuffered)
        }.setName(s"domain_${domain.name}")
      }
    }
    io.config.active := ~io.resets
  }
}
