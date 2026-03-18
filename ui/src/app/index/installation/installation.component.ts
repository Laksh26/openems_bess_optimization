// @ts-strict-ignore
import { Component } from "@angular/core";
import { Router } from "@angular/router";
import { AddEdgeToUserRequest } from "src/app/shared/jsonrpc/request/addEdgeToUserRequest";
import { AddEdgeToUserResponse } from "src/app/shared/jsonrpc/response/addEdgeToUserResponse";
import { Service, Websocket } from "src/app/shared/shared";
import { environment } from "src/environments";

@Component({
    selector: "installation",
    templateUrl: "./installation.component.html",
    standalone: false,
})
export class InstallationComponent {

    protected readonly environment = environment;
    protected setupPassword = "";
    protected isSubmitting = false;

    constructor(
        private readonly router: Router,
        private readonly service: Service,
        private readonly websocket: Websocket,
    ) { }

    protected async addEdge(): Promise<void> {
        const setupPassword = this.setupPassword?.trim();
        if (!setupPassword || this.isSubmitting) {
            return;
        }

        this.isSubmitting = true;
        try {
            const response = await this.websocket.sendRequest<AddEdgeToUserResponse>(new AddEdgeToUserRequest({
                setupPassword,
            }));

            const edgeId = response?.result?.edge?.id;
            if (edgeId) {
                await this.router.navigate(["/device", edgeId]);
                return;
            }

            this.service.toast("Edge was added, but no edge id was returned.", "warning");
            await this.router.navigate(["/overview"]);
        } catch (error) {
            const message = error?.error?.message ?? error?.message ?? "Failed to add OpenEMS.";
            this.service.toast(message, "danger", 6000);
        } finally {
            this.isSubmitting = false;
        }
    }

    protected async backToOverview(): Promise<void> {
        await this.router.navigate(["/overview"]);
    }
}
