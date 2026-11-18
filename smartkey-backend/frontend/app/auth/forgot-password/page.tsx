import { Suspense } from "react";
import { AccountPage } from "../../../components/auth/AccountPage";

export default function ForgotPasswordPage() { return <Suspense><AccountPage mode="forgot" /></Suspense>; }
