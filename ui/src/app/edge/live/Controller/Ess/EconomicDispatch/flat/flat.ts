// @ts-strict-ignore
import { Component } from "@angular/core";
import { AbstractFlatWidget } from "src/app/shared/components/flat/abstract-flat-widget";
import { ChannelAddress, CurrentData } from "src/app/shared/shared";

@Component({
    selector: "oe-controller-ess-economicdispatch",
    templateUrl: "./flat.html",
    standalone: false,
})
export class Controller_Ess_EconomicDispatchComponent extends AbstractFlatWidget {

    protected targetActivePower: number | null = null;
    protected scheduleAvailable: boolean | null = null;
    protected scheduledPeriods: number | null = null;
    protected pythonGridSalePower: number | null = null;
    protected pythonGridPurchasePower: number | null = null;
    protected pythonSoePercent: number | null = null;
    protected simulationsPerQuarter: number | null = null;
    protected generationsPerQuarter: number | null = null;

    protected override getChannelAddresses() {
        return [
            new ChannelAddress(this.component.id, "TargetActivePower"),
            new ChannelAddress(this.component.id, "ScheduleAvailable"),
            new ChannelAddress(this.component.id, "ScheduledPeriods"),
            new ChannelAddress(this.component.id, "PythonGridSalePower"),
            new ChannelAddress(this.component.id, "PythonGridPurchasePower"),
            new ChannelAddress(this.component.id, "PythonSoePercent"),
            new ChannelAddress("_energy", "SimulationsPerQuarter"),
            new ChannelAddress("_energy", "GenerationsPerQuarter"),
        ];
    }

    protected override onCurrentData(currentData: CurrentData) {
        this.targetActivePower = this.parseNumber(currentData.allComponents[this.component.id + "/TargetActivePower"]);
        this.scheduleAvailable = this.parseBoolean(currentData.allComponents[this.component.id + "/ScheduleAvailable"]);
        this.scheduledPeriods = this.parseNumber(
            currentData.allComponents[this.component.id + "/ScheduledPeriods"]
            ?? currentData.allComponents["_energy/ScheduledPeriods"],
        );
        this.pythonGridSalePower = this.parseNumber(currentData.allComponents[this.component.id + "/PythonGridSalePower"]);
        this.pythonGridPurchasePower = this.parseNumber(currentData.allComponents[this.component.id + "/PythonGridPurchasePower"]);
        this.pythonSoePercent = this.parseNumber(currentData.allComponents[this.component.id + "/PythonSoePercent"]);
        this.simulationsPerQuarter = this.parseNumber(currentData.allComponents["_energy/SimulationsPerQuarter"]);
        this.generationsPerQuarter = this.parseNumber(currentData.allComponents["_energy/GenerationsPerQuarter"]);

        if (this.scheduleAvailable === null && this.scheduledPeriods !== null) {
            this.scheduleAvailable = this.scheduledPeriods > 0;
        }
    }

    protected get scheduleAvailableText(): string {
        if (this.scheduleAvailable === null) {
            return "-";
        }
        return this.scheduleAvailable
            ? this.translate.instant("GENERAL.ACTIVE")
            : this.translate.instant("GENERAL.INACTIVE");
    }

    protected get targetActivePowerText(): string {
        if (this.targetActivePower === null) {
            return "-";
        }
        return this.targetActivePower + " W";
    }

    protected get scheduledPeriodsText(): string {
        return this.formatInt(this.scheduledPeriods);
    }

    protected get pythonGridSalePowerText(): string {
        if (this.pythonGridSalePower === null) {
            return "-";
        }
        return this.pythonGridSalePower + " W";
    }

    protected get pythonGridPurchasePowerText(): string {
        if (this.pythonGridPurchasePower === null) {
            return "-";
        }
        return this.pythonGridPurchasePower + " W";
    }

    protected get pythonSoePercentText(): string {
        if (this.pythonSoePercent === null) {
            return "-";
        }
        return this.pythonSoePercent + " %";
    }

    protected get simulationsPerQuarterText(): string {
        return this.formatInt(this.simulationsPerQuarter);
    }

    protected get generationsPerQuarterText(): string {
        return this.formatInt(this.generationsPerQuarter);
    }

    private formatInt(value: number | null): string {
        return value === null ? "-" : String(value);
    }

    private parseNumber(value: unknown): number | null {
        if (typeof value === "number" && Number.isFinite(value)) {
            return value;
        }
        if (typeof value === "string") {
            const normalized = value.trim().toLowerCase();
            if (normalized.length === 0 || normalized === "undefined" || normalized === "null" || normalized === "-") {
                return null;
            }
            const parsed = Number(value);
            return Number.isFinite(parsed) ? parsed : null;
        }
        return null;
    }

    private parseBoolean(value: unknown): boolean | null {
        if (typeof value === "boolean") {
            return value;
        }
        if (value === 1) {
            return true;
        }
        if (value === 0) {
            return false;
        }
        if (typeof value === "string") {
            const normalized = value.trim().toLowerCase();
            if (normalized === "true" || normalized === "1") {
                return true;
            }
            if (normalized === "false" || normalized === "0") {
                return false;
            }
        }
        return null;
    }
}
