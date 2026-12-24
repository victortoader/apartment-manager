// Shapes of the JSON the backend sends (see backend/src/main/java/com/apartmentmanager/model).
// Java LocalDate/LocalDateTime arrive as ISO strings; nullable Java fields are `| null` here.

export type Role = 'OWNER' | 'ADMIN' | 'TENANT';

export type ApartmentStatus = 'AVAILABLE_IMMEDIATELY' | 'AVAILABLE_FROM' | 'RENTED';

export type TicketStatus = 'NEW' | 'IN_PROGRESS' | 'DONE' | 'REJECTED';

/** The logged-in user, as kept by AuthContext. */
export interface AuthUser {
  id: number;
  username: string;
  role: Role;
  /** Only for a TENANT with an assigned apartment. */
  apartmentId?: number | null;
}

export interface User {
  id: number;
  username: string;
  role: Role;
  email: string | null;
  apartment?: Apartment | null;
}

export interface Contact {
  id: number;
  name: string;
  value: string;
}

export interface Note {
  id: number;
  content: string;
  createdAt: string;
}

export interface Apartment {
  id: number;
  title: string;
  description: string | null;
  location: string | null;
  price: number | null;
  rooms: number | null;
  area: number | null;
  photoPaths: string[] | null;
  metadata: string[] | null;
  /** Usernames of the TENANT users assigned to it, comma-separated (Apartment.getTenant()) */
  tenant?: string | null;
  contacts?: Contact[];
  presentation: string | null;
  status: ApartmentStatus | null;
  availableFrom: string | null;
  createdAt?: string;
}

/** GET /api/apartments/summary (ApartmentSummaryDto) */
export interface ApartmentSummary {
  id: number;
  title: string;
  location: string | null;
  price: number | null;
  rooms: number | null;
  area: number | null;
  tenant: string | null;
  photoPaths: string[] | null;
  recentBills: Pick<BillPayment, 'id' | 'originalFileName' | 'storedFileName' | 'billType' | 'uploadDate'>[];
  openTickets: number;
}

export type DocumentType = 'bill' | 'proof';

/** A billing document: a bill or a proof of payment (see GLOSSARY.md). */
export interface BillPayment {
  id: number;
  originalFileName: string;
  storedFileName: string;
  contentType: string | null;
  billType: string | null;
  documentType: DocumentType | null;
  documentTypeUncertain: boolean | null;
  extractedAmount: number | null;
  amountConfirmed: boolean | null;
  extractedCurrency: string | null;
  ocrConfidence: number | null;
  ocrFailed: boolean | null;
  uploadDate: string;
  /** null for documents fetched by email */
  uploadedBy?: User | null;
}

/** An apartment document (HandoverProtocol in the backend). */
export interface ApartmentDocument {
  id: number;
  fileName: string;
  originalName: string;
  contentType: string | null;
  documentType: 'HANDOVER_PROTOCOL' | 'BILLS' | 'PHOTOS' | 'OTHER' | null;
  createdAt: string;
}

export interface Ticket {
  id: number;
  title: string;
  description: string | null;
  status: TicketStatus;
  apartment?: Apartment | null;
  createdBy?: User | null;
  createdAt: string;
  updatedAt: string;
  photoPaths: string[] | null;
}

export interface Application {
  id: number;
  applicantName: string;
  applicantEmail: string | null;
  applicantPhone: string | null;
  storedFileName: string;
  originalFileName: string;
  submittedAt: string;
  formData: string | null;
}

export interface InspectionRowPhoto {
  id: number | null;
  storedFileName?: string;
  originalFileName: string | null;
}

export interface InspectionRow {
  id: number | null;
  detail: string;
  text: string;
  /** '', 'new', 'normal', 'defect' or 'missing' */
  status: string;
  costShare: string;
  photos: InspectionRowPhoto[];
}

export interface InspectionSection {
  id: number | null;
  title: string;
  rows: InspectionRow[];
}

/** A handover inspection. The form edits it as is; confirmations and signatures travel as JSON strings. */
export interface Inspection {
  id?: number;
  documentType: string;
  date: string;
  time: string;
  companyName: string;
  firstName: string;
  previousName: string;
  previousFirstName: string;
  previousAddress: string;
  previousPostalCode: string;
  previousCity: string;
  previousPhone: string;
  previousEmail: string;
  companyAddress: string;
  companyPostalCode: string;
  companyCity: string;
  companyPhone: string;
  companyEmail: string;
  property: string;
  objectNumber: string;
  rentalObject: string;
  incomingParty: string;
  /** JSON array of strings */
  confirmationsJson: string;
  /** JSON array of InspectionSignature */
  signaturesJson: string;
  generatedProtocolId?: number | null;
  sections: InspectionSection[];
}

export interface InspectionSignature {
  role: string;
  name: string;
  city: string;
  /** PNG data URL, '' until signed */
  signature: string;
}

/** Java LocalDateTime is serialized either as an ISO string or as [y, M, d, h, m, s] (month 1-based). */
export type JavaDateTime = string | number[];

export interface AuditLogEntry {
  id: number;
  username: string | null;
  role: string | null;
  action: string | null;
  details: string | null;
  ipAddress: string | null;
  timestamp: JavaDateTime | null;
}

/** Currency code -> units per 1 EUR. */
export type ExchangeRates = Record<string, number>;

/** GET /api/exchange-rates (ExchangeRateService.Rates), BNR reference rates. */
export interface ExchangeRatesResponse {
  base: string;
  date: string;
  source: string;
  rates: ExchangeRates;
}
