import { Suspense } from "react";
import { AccountPage } from "../../../components/auth/AccountPage";

export default function VerifyPage() { return <Suspense><AccountPage mode="verify" /></Suspense>; }
