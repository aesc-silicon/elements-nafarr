// SPDX-FileCopyrightText: 2026 aesc silicon
//
// SPDX-License-Identifier: CERN-OHL-W-2.0
//
// Renode functional model of the Nafarr general-purpose timer (nafarr.system.timer.TimerCtrl),
// for the single-timer / single-channel / 16-bit / 8-bit-prescaler configuration
// (TimerCtrl.Parameter.small()) used by ElemRV-N and ElemRV-H. Register-accurate; the counter
// advances in virtual time and raises IRQ on compare/overflow so timer-driven firmware runs. It
// is NOT a co-simulated RTL model; it exists so the general-purpose timer can stay functional
// and out of the co-simulation for speed. Wire IRQ to its PLIC source, e.g. `-> plic@1`.
//
// Counter behaviour (per prescaler tick while enabled, as in the RTL):
//   - the counter counts 0..bound and then restarts at 0; bound = 0xFFFF in free-run mode and
//     reload in periodic/one-shot mode. A counter above reload counts up to 0xFFFF and wraps
//     to 0 without an overflow event.
//   - leaving the bound raises overflow (pending bit 0); one-shot mode clears the control
//     register.
//   - leaving the compare value raises compare match (pending bit 1).
//   - writing control with bit 8 set raises compare match at once; the bit reads 0.
//   Pending bits latch independent of irqMask; IRQ = |(pending & mask).
//
// Register map (offsets from base; regOffset = IpIdentification.length = 8):
//   0x00 header    (RO)  IpIdentification (api<<24 | length<<16 | id=23) = 0x00080017
//   0x04 version   (RO)  1.1.0
//   0x08 info      (RO)  prescalerWidth<<24 | width<<16 | channelCount<<8 | count = 0x08100101
//   0x0C irqPending(W1C) [0]=overflow [1]=compare-match; write-1-to-clear
//   0x10 irqMask   (RW)  output-IRQ enable per source
//   0x14 control   (RW)  [0]=enable [2:1]=mode (00=free-run 01=periodic 10=one-shot)
//                        [8]=force compare (write-1 strobe)
//   0x18 prescaler (RW)  clock divider (tick every prescaler+1)
//   0x1C counter   (RW)  read live value; write preloads unless a tick updates the counter
//   0x20 reload    (RW)  upper bound in periodic/one-shot mode
//   0x24 compare   (RW)  channel-0 compare value (reset 0xFFFF)
//
using Antmicro.Renode.Core;
using Antmicro.Renode.Logging;
using Antmicro.Renode.Peripherals.Bus;
using Antmicro.Renode.Peripherals.Timers;
using Antmicro.Renode.Time; // Direction, WorkMode

namespace Antmicro.Renode.Peripherals.Timers
{
    public class TimerCtrl : IDoubleWordPeripheral, IKnownSize
    {
        public TimerCtrl(IMachine machine, long frequency = 30000000)
        {
            IRQ = new GPIO();
            // The LimitTimer measures the ticks until the next event; baseValue holds the
            // counter value at the time it was last restarted.
            timer = new LimitTimer(machine.ClockSource, (ulong)frequency, this, "timer",
                                   limit: 1, direction: Direction.Ascending,
                                   enabled: false, workMode: WorkMode.Periodic,
                                   eventEnabled: true, autoUpdate: true);
            timer.LimitReached += OnLimitReached;
            Reset();
        }

        public void Reset()
        {
            timer.Enabled = false;
            control = 0;
            prescaler = 0;
            reload = 0;
            compare = CounterMax;
            pending = 0;
            mask = 0;
            baseValue = 0;
            timer.Value = 0;
            timer.Divider = 1;
            IRQ.Set(false);
        }

        public uint ReadDoubleWord(long offset)
        {
            switch(offset)
            {
                case HeaderOffset:     return Header;
                case VersionOffset:    return 0x01010000; // 1.1.0
                case InfoOffset:       return Info;
                case IrqPendingOffset: return pending;
                case IrqMaskOffset:    return mask;
                case ControlOffset:    return control;
                case PrescalerOffset:  return prescaler;
                case CounterOffset:    return CurrentValue();
                case ReloadOffset:     return reload;
                case CompareOffset:    return compare;
                default:
                    this.Log(LogLevel.Warning, "Unhandled read at offset 0x{0:X}", offset);
                    return 0;
            }
        }

        public void WriteDoubleWord(long offset, uint value)
        {
            switch(offset)
            {
                case IrqPendingOffset:  // write-1-to-clear
                    pending &= ~(value & IrqSources);
                    UpdateIrq();
                    return;
                case IrqMaskOffset:
                    mask = value & IrqSources;
                    UpdateIrq();
                    return;
                case ControlOffset:
                    Resync();
                    control = value & 0x7u;
                    if((value & ForceCompare) != 0)
                    {
                        pending |= CompareIrq;
                        UpdateIrq();
                    }
                    Schedule();
                    return;
                case PrescalerOffset:
                    Resync();
                    prescaler = value & PrescalerMask;
                    Schedule();
                    return;
                case CounterOffset:
                    // The RTL ignores the preload when a tick updates the counter in the same
                    // cycle; with prescaler 0 that is every cycle while enabled.
                    if(!Enabled || prescaler != 0)
                    {
                        Resync();
                        baseValue = value & CounterMax;
                        Schedule();
                    }
                    return;
                case ReloadOffset:
                    Resync();
                    reload = value & CounterMax;
                    Schedule();
                    return;
                case CompareOffset:
                    Resync();
                    compare = value & CounterMax;
                    Schedule();
                    return;
                case HeaderOffset:
                case VersionOffset:
                case InfoOffset:
                    this.Log(LogLevel.Warning, "Write to read-only register at offset 0x{0:X}", offset);
                    return;
                default:
                    this.Log(LogLevel.Warning, "Unhandled write at offset 0x{0:X}", offset);
                    return;
            }
        }

        public long Size => 0x1000;
        public GPIO IRQ { get; }

        private bool Enabled => (control & 0x1u) != 0;
        private uint Mode => (control >> 1) & 0x3u; // 0=free-run 1=periodic 2=one-shot
        private uint Bound => (Mode == 0) ? CounterMax : reload;

        // Counter value after `ticks` ticks starting at `start`.
        private uint Advance(uint start, ulong ticks)
        {
            if(start > Bound)
            {
                ulong toWrap = (ulong)(CounterMax - start) + 1;
                if(ticks < toWrap)
                {
                    return start + (uint)ticks;
                }
                ticks -= toWrap;
                start = 0;
            }
            return (uint)((start + ticks) % ((ulong)Bound + 1));
        }

        // Ticks until the counter, starting at `start`, leaves `target`; 0 if it never does.
        private ulong TicksUntilLeaving(uint start, uint target)
        {
            if(start > Bound)
            {
                if(target >= start)
                {
                    return (ulong)(target - start) + 1;
                }
                if(target > Bound)
                {
                    return 0;
                }
                return (ulong)(CounterMax - start) + 1 + target + 1;
            }
            if(target > Bound)
            {
                return 0;
            }
            if(target >= start)
            {
                return (ulong)(target - start) + 1;
            }
            return (ulong)(Bound - start) + 1 + target + 1;
        }

        private uint CurrentValue()
        {
            return timer.Enabled ? Advance(baseValue, timer.Value) : baseValue;
        }

        private void Resync()
        {
            baseValue = CurrentValue();
            timer.Enabled = false;
            timer.Value = 0;
        }

        private void Schedule()
        {
            timer.Enabled = false;
            timer.Value = 0;
            if(!Enabled)
            {
                return;
            }
            ulong next = TicksUntilLeaving(baseValue, Bound);
            ulong toCompare = TicksUntilLeaving(baseValue, compare);
            if(next == 0 || (toCompare != 0 && toCompare < next))
            {
                next = toCompare;
            }
            if(next == 0)
            {
                // Counter above reload: count up to the wrap and reschedule from 0.
                next = (ulong)(CounterMax - baseValue) + 1;
            }
            timer.Divider = prescaler + 1;
            timer.Limit = next;
            timer.Enabled = true;
        }

        private void OnLimitReached()
        {
            uint left = Advance(baseValue, timer.Limit - 1);
            baseValue = Advance(baseValue, timer.Limit);
            if(left == Bound)
            {
                pending |= OverflowIrq;
                if(Mode == 2) // one-shot: hardware clears the control register on completion
                {
                    control = 0;
                }
            }
            if(left == compare)
            {
                pending |= CompareIrq;
            }
            UpdateIrq();
            Schedule();
        }

        private void UpdateIrq()
        {
            IRQ.Set((pending & mask) != 0);
        }

        private uint control;
        private uint prescaler;
        private uint reload;
        private uint compare;
        private uint pending;
        private uint mask;
        private uint baseValue;
        private readonly LimitTimer timer;

        private const uint CounterMax = 0xFFFF; // width = 16
        private const uint PrescalerMask = 0xFF; // prescalerWidth = 8
        private const uint OverflowIrq = 0x1u;
        private const uint CompareIrq = 0x2u;
        private const uint IrqSources = OverflowIrq | CompareIrq;
        private const uint ForceCompare = 0x100u; // control bit 8 + channel
        // IpIdentification: id = Timer = 23, length = 8, api = 0.
        private const uint Header = (0u << 24) | (8u << 16) | 23u;
        // info: prescalerWidth=8, width=16, channelCount=1, count=1.
        private const uint Info = (8u << 24) | (16u << 16) | (1u << 8) | 1u;

        private const long HeaderOffset = 0x00;
        private const long VersionOffset = 0x04;
        private const long InfoOffset = 0x08;
        private const long IrqPendingOffset = 0x0C;
        private const long IrqMaskOffset = 0x10;
        private const long ControlOffset = 0x14;
        private const long PrescalerOffset = 0x18;
        private const long CounterOffset = 0x1C;
        private const long ReloadOffset = 0x20;
        private const long CompareOffset = 0x24;
    }
}
