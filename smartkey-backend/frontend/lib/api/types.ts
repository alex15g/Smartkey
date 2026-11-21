export type PaymentMethod = "CASH" | "BANK_TRANSFER" | "REVOLUT";

export interface PublicProperty {
  slug: string;
  name: string;
  description: string;
  location: string;
  publicEmail: string | null;
  publicPhone: string | null;
  checkInTime: string;
  checkOutTime: string;
  timezone: string;
  currency: string;
  termsVersion: string;
  termsText: string;
  cancellationPolicyVersion: string;
  cancellationPolicy: string;
  guestCancellationEnabled: boolean;
  cancellationDeadlineHours: number;
  paymentMethods: { method: PaymentMethod; instructions: string }[];
  featuredCabins: { id: string; name: string; description: string; capacity: number; imageUrl: string | null }[];
  faq: { question: string; answer: string }[];
}

export interface PublicCabin {
  id: string;
  propertySlug: string;
  propertyName: string;
  location: string;
  name: string;
  description: string;
  capacity: number;
  facilities: string[];
  houseRules: string;
  timezone: string;
  currency: string;
  checkInTime: string;
  checkOutTime: string;
  photos: { id: string; url: string; order: number }[];
  instantBooking?: boolean;
  startingPricePerNight?: number | null;
  startingPriceCurrency?: string | null;
}

export type ExtraMode = "PER_STAY" | "PER_NIGHT";

export interface PublicExtra {
  id: string;
  name: string;
  description: string | null;
  price: number;
  mode: ExtraMode;
  currency: string;
}

export interface PriceQuote {
  currency: string;
  nights: number;
  nightly: { date: string; price: number }[];
  accommodation: number;
  longStayDiscount: number;
  lastMinuteDiscount?: number;
  gapDiscount?: number;
  couponDiscount?: number;
  couponCode?: string | null;
  extras?: { id: string; name: string; mode: ExtraMode; unitPrice: number; units: number; lineTotal: number }[];
  extrasTotal?: number;
  extraGuests: number;
  cleaningFee: number;
  total: number;
}

export interface Availability {
  cabinId: string;
  timezone: string;
  from: string;
  to: string;
  unavailablePeriods: { checkIn: string; checkOut: string }[];
}

export interface GuestStayTimeRequest {
  kind: "EARLY_CHECK_IN" | "LATE_CHECK_OUT";
  status: "PENDING" | "APPROVED" | "REJECTED";
  requestedAt: string;
  decisionReason: string | null;
}

export interface GuestReservation {
  guestName: string;
  status: string;
  propertyName: string;
  location: string;
  cabinName: string;
  checkIn: string;
  checkOut: string;
  guestCount: number;
  paymentMethod: PaymentMethod | null;
  paymentInstructions: string | null;
  paymentStatus: string;
  cancellationPolicyVersion: string | null;
  cancellationPolicy: string | null;
  cancellationAllowed: boolean;
  standardCheckInTime: string;
  timezone: string;
  arrivalInstructions: string;
  earlyCheckInRequestAllowed: boolean;
  lateCheckOutRequestAllowed: boolean;
  stayTimeRequests: GuestStayTimeRequest[];
  houseRules: string | null;
  houseGuide: { title: string; body: string }[];
  checkInAllowed: boolean;
  onlineCheckIn: GuestCheckIn | null;
  totalPrice?: number | null;
  amountPaid?: number | null;
  amountDue?: number | null;
  priceCurrency?: string | null;
}

export interface GuestCheckIn {
  estimatedArrivalTime: string;
  vehiclePlate: string | null;
  completedAt: string;
}

export interface ReservationCreated {
  status: string;
  guestReservationUrl?: string | null;
  checkIn: string;
  checkOut: string;
}
