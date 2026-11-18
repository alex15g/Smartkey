import { Suspense } from "react";
import { AccountPage } from "../../../components/auth/AccountPage";

export default function ResetPasswordPage() { return <Suspense><AccountPage mode="reset" /></Suspense>; }
