import { api } from "./api";

export interface ModificationChoice {
    id: number;
    title: string;
}

export interface FoundArticle {
    localPartId: number;
    brand: string;
    number: string;
    title: string;
    price: number;
    stockQuantity: number;
}

export interface PartFinderResult {
    status: "INVALID" | "NO_VEHICLE" | "CHOOSE_MODIFICATION" | "NO_PARTS" | "FOUND" | string;
    vehicle: string;
    message: string;
    modifications: ModificationChoice[];
    parts: FoundArticle[];
    selectedModificationId: number | null;
}

export async function searchByVehicle(
    vehicle: string,
    part: string,
    modificationId: number | null = null,
): Promise<PartFinderResult> {
    const response = await api.post<PartFinderResult>("/part-finder/search", {
        vehicle,
        part,
        modificationId,
    });
    return response.data;
}
