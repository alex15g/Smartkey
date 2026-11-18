import { Suspense } from "react";
import { AccountPage } from "../../../components/auth/AccountPage";

export default function RegisterPage() { return <Suspense><AccountPage mode="register" /></Suspense>; }
