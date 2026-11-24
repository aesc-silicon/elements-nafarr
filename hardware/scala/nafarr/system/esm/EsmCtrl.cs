// SPDX-FileCopyrightText: 2026 aesc silicon
//
// SPDX-License-Identifier: CERN-OHL-W-2.0
//
// Renode functional model of the Nafarr Error Signaling Module (nafarr.system.esm.EsmCtrl).
//
// Hardware error inputs are GPIO inputs of this peripheral (`-> esm@N`); software injection ORs
// into them while injectEnable is set. While the ESM is enabled, active inputs latch into the
// pending bits of every level they are routed to:
//   INFO/WARN pending -> IRQ (wire to the PLIC source of the ESM)
//   FATAL pending     -> SoC error signal immediately
//   ERROR pending     -> SoC error signal once the grace period (errorCounter + 1 cycles of
//                        `frequency`) expires while any ERROR bit is still pending
// The SoC error signal resets the machine, like the reset controller does for the system,
// debug and flash domains on silicon. The 2-FF input synchroniser is not modeled.
//
// Register map (offsets from base; Regs base = IpIdentification.length = 8):
//   0x00 header       (RO)  IpIdentification (id = Esm = 22)
//   0x04 version      (RO)  1.0.0
//   0x08 info         (RO)  locked[24] | counterWidth[23:16] | bankCount[15:9] | inputCount[8:0]
//   0x0C control      (RW)  enable[0], lock[1], injectEnable[2]
//   0x10 status       (RO)  counterActive[0], errorSignal[1]
//   0x14 errorCounter (RW)  grace-period reload value (locked)
//   0x28 + n*0x10     bank n: enable, pending (W1C), raw (RO), inject
//   Enable/pending layout: [31:24]=FATAL [23:16]=ERROR [15:8]=WARN [7:0]=INFO
//
using System;
using Antmicro.Renode.Core;
using Antmicro.Renode.Exceptions;
using Antmicro.Renode.Logging;
using Antmicro.Renode.Peripherals.Bus;
using Antmicro.Renode.Peripherals.Timers;
using Antmicro.Renode.Time;

namespace Antmicro.Renode.Peripherals.Miscellaneous
{
    public class EsmCtrl : IDoubleWordPeripheral, IKnownSize, IGPIOReceiver
    {
        public EsmCtrl(IMachine machine, int numberOfInputs = 5, long frequency = 50000000,
                       int counterWidth = 16)
        {
            if(numberOfInputs < 1 || numberOfInputs > 256)
            {
                throw new ConstructionException("numberOfInputs must be 1..256");
            }
            this.machine = machine;
            this.numberOfInputs = numberOfInputs;
            this.counterWidth = counterWidth;
            bankCount = (numberOfInputs + 7) / 8;
            counterMask = counterWidth >= 32 ? uint.MaxValue : (1u << counterWidth) - 1;
            hwInputs = new bool[numberOfInputs];
            enable = new uint[bankCount];
            pending = new uint[bankCount];
            inject = new uint[bankCount];
            IRQ = new GPIO();
            graceTimer = new LimitTimer(machine.ClockSource, (ulong)frequency, this, "grace",
                                        limit: 1, direction: Direction.Ascending,
                                        enabled: false, workMode: WorkMode.OneShot,
                                        eventEnabled: true);
            graceTimer.LimitReached += () => RaiseErrorSignal("ERROR grace period expired");
            Reset();
        }

        public void Reset()
        {
            graceTimer.Enabled = false;
            enabled = false;
            locked = false;
            injectEnable = false;
            errorCounter = counterMask;
            for(var i = 0; i < bankCount; i++)
            {
                enable[i] = 0;
                pending[i] = 0;
                inject[i] = 0;
            }
            IRQ.Set(false);
        }

        public void OnGPIO(int number, bool value)
        {
            if(number < 0 || number >= numberOfInputs)
            {
                this.Log(LogLevel.Warning, "Input {0} out of range", number);
                return;
            }
            hwInputs[number] = value;
            Update();
        }

        public uint ReadDoubleWord(long offset)
        {
            switch(offset)
            {
                case HeaderOffset:       return (uint)((Length << 16) | Id);
                case VersionOffset:      return 0x01000000; // 1.0.0
                case InfoOffset:
                    return (1u << 24) | ((uint)counterWidth << 16) | ((uint)bankCount << 9) |
                           (uint)numberOfInputs;
                case ControlOffset:
                    return (enabled ? 1u : 0) | (locked ? 2u : 0) | (injectEnable ? 4u : 0);
                case StatusOffset:
                    return (graceTimer.Enabled ? 1u : 0) | (errorSignal ? 2u : 0);
                case ErrorCounterOffset: return errorCounter;
            }
            if(TryGetBank(offset, out var bank, out var register))
            {
                switch(register)
                {
                    case BankEnable:  return enable[bank];
                    case BankPending: return pending[bank];
                    case BankRaw:     return ActiveInputs(bank);
                    case BankInject:  return inject[bank];
                }
            }
            this.Log(LogLevel.Warning, "Unhandled read at offset 0x{0:X}", offset);
            return 0;
        }

        public void WriteDoubleWord(long offset, uint value)
        {
            switch(offset)
            {
                case ControlOffset:
                    if((value & 2u) != 0)
                    {
                        locked = true;
                        injectEnable = false;
                        for(var i = 0; i < bankCount; i++)
                        {
                            inject[i] = 0;
                        }
                    }
                    else if(!locked)
                    {
                        enabled = (value & 1u) != 0;
                        injectEnable = (value & 4u) != 0;
                    }
                    else if((value & 1u) != 0)
                    {
                        enabled = true;
                    }
                    Update();
                    return;
                case ErrorCounterOffset:
                    if(!locked)
                    {
                        errorCounter = value & counterMask;
                    }
                    return;
                case HeaderOffset:
                case VersionOffset:
                case InfoOffset:
                case StatusOffset:
                    this.Log(LogLevel.Warning, "Write to read-only register at offset 0x{0:X}", offset);
                    return;
            }
            if(TryGetBank(offset, out var bank, out var register))
            {
                switch(register)
                {
                    case BankEnable:
                        enable[bank] = locked
                            ? (enable[bank] & 0xFFFF0000u) | (value & 0xFFFFu)
                            : value;
                        enable[bank] &= LaneMask(bank);
                        Update();
                        return;
                    case BankPending:
                        pending[bank] &= ~value;
                        Update();
                        return;
                    case BankInject:
                        if(injectEnable && !locked)
                        {
                            inject[bank] = value & 0xFFu;
                            Update();
                        }
                        return;
                    case BankRaw:
                        this.Log(LogLevel.Warning, "Write to read-only register at offset 0x{0:X}", offset);
                        return;
                }
            }
            this.Log(LogLevel.Warning, "Unhandled write at offset 0x{0:X}", offset);
        }

        public long Size => 0x1000;
        public GPIO IRQ { get; }

        private bool errorSignal => fatalPending || errorExpired;
        private bool fatalPending => AnyPending(24);

        private bool TryGetBank(long offset, out int bank, out long register)
        {
            bank = 0;
            register = 0;
            if(offset < BanksOffset)
            {
                return false;
            }
            bank = (int)((offset - BanksOffset) / BankStride);
            register = (offset - BanksOffset) % BankStride;
            return bank < bankCount;
        }

        private uint LaneMask(int bank)
        {
            var inputs = Math.Min(8, numberOfInputs - bank * 8);
            var lane = (1u << inputs) - 1;
            return lane | (lane << 8) | (lane << 16) | (lane << 24);
        }

        private uint ActiveInputs(int bank)
        {
            uint active = 0;
            for(var i = 0; i < 8 && bank * 8 + i < numberOfInputs; i++)
            {
                if(hwInputs[bank * 8 + i])
                {
                    active |= 1u << i;
                }
            }
            if(injectEnable)
            {
                active |= inject[bank];
            }
            return active;
        }

        private bool AnyPending(int shift)
        {
            for(var i = 0; i < bankCount; i++)
            {
                if(((pending[i] >> shift) & 0xFFu) != 0)
                {
                    return true;
                }
            }
            return false;
        }

        private void Update()
        {
            if(enabled)
            {
                for(var i = 0; i < bankCount; i++)
                {
                    var active = ActiveInputs(i);
                    var lanes = active | (active << 8) | (active << 16) | (active << 24);
                    pending[i] |= lanes & enable[i];
                }
            }

            IRQ.Set(AnyPending(0) || AnyPending(8));

            if(!AnyPending(16))
            {
                graceTimer.Enabled = false;
                errorExpired = false;
            }
            else if(!graceTimer.Enabled && !errorExpired)
            {
                if(errorCounter == 0)
                {
                    RaiseErrorSignal("ERROR pending");
                    return;
                }
                graceTimer.Value = 0;
                graceTimer.Limit = (ulong)errorCounter + 1;
                graceTimer.Enabled = true;
            }

            if(fatalPending)
            {
                RaiseErrorSignal("FATAL pending");
            }
        }

        private void RaiseErrorSignal(string reason)
        {
            errorExpired = true;
            this.Log(LogLevel.Info, "SoC error signal ({0}), resetting machine", reason);
            machine.RequestReset();
        }

        private readonly IMachine machine;
        private readonly int numberOfInputs;
        private readonly int counterWidth;
        private readonly int bankCount;
        private readonly uint counterMask;
        private readonly bool[] hwInputs;
        private readonly uint[] enable;
        private readonly uint[] pending;
        private readonly uint[] inject;
        private readonly LimitTimer graceTimer;
        private bool enabled;
        private bool locked;
        private bool injectEnable;
        private bool errorExpired;
        private uint errorCounter;

        private const int Length = 8;
        private const int Id = 22;

        private const long HeaderOffset = 0x00;
        private const long VersionOffset = 0x04;
        private const long InfoOffset = 0x08;
        private const long ControlOffset = 0x0C;
        private const long StatusOffset = 0x10;
        private const long ErrorCounterOffset = 0x14;
        private const long BanksOffset = 0x28;
        private const long BankStride = 0x10;
        private const long BankEnable = 0x00;
        private const long BankPending = 0x04;
        private const long BankRaw = 0x08;
        private const long BankInject = 0x0C;
    }
}
