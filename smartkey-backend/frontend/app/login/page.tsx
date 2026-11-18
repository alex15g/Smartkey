import { Suspense } from "react";
import { AccountPage } from "../../components/auth/AccountPage";

export default function LoginPage() { return <Suspense><AccountPage mode="login" /></Suspense>; }
