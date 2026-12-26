import React, {useState} from 'react';
import {User} from '@/entities/User';
import {Button} from '@/components/ui/button';
import {Input} from '@/components/ui/input';
import {Label} from '@/components/ui/label';
import {Card, CardContent, CardDescription, CardFooter, CardHeader, CardTitle} from '@/components/ui/card';
import {Link, useNavigate} from 'react-router-dom';
import {useToast} from '@/components/ui/use-toast';
import {Film, AlertCircle} from 'lucide-react';
import {GOOGLE_LOGIN_URL} from '@/api/config';
import LegalTrans from '@/legal/LegalTrans';
import {useTranslation} from 'react-i18next';

// Letters of any alphabet, and what joins two names. The server checks the same (NameValidator).
const NAME = /^\p{L}[\p{L}\p{M}'’ -]*$/u;

const Register = () => {
    const {t} = useTranslation('auth');
    const [formData, setFormData] = useState({
        firstname: '',
        lastname: '',
        username: '',
        email: '',
        password: ''
    });
    const navigate = useNavigate();
    const {toast} = useToast();
    const [loading, setLoading] = useState(false);
    const [errors, setErrors] = useState({});

    const handleChange = (e) => {
        setFormData({...formData, [e.target.id]: e.target.value});
    };

    const validate = () => {
        const newErrors = {};

        if (!formData.firstname.trim()) {
            newErrors.firstname = t("register.errors.firstRequired");
        } else if (!NAME.test(formData.firstname.trim())) {
            newErrors.firstname = t("register.errors.firstLetters");
        }

        if (!formData.lastname.trim()) {
            newErrors.lastname = t("register.errors.lastRequired");
        } else if (!NAME.test(formData.lastname.trim())) {
            newErrors.lastname = t("register.errors.lastLetters");
        }

        if (!formData.username.trim()) {
            newErrors.username = t("register.errors.usernameRequired");
        } else if (!/^[A-Za-z][A-Za-z0-9]{3,}$/.test(formData.username.trim())) {
            newErrors.username = t("register.errors.usernameFormat");
        }

        if (!formData.email.trim()) {
            newErrors.email = t("register.errors.emailRequired");
        } else if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(formData.email.trim())) {
            newErrors.email = t("register.errors.emailInvalid");
        }

        if (!formData.password) {
            newErrors.password = t("register.errors.passwordRequired");
        } else if (formData.password.length < 8) {
            newErrors.password = t("register.errors.passwordLength");
        }

        setErrors(newErrors);
        return Object.keys(newErrors).length === 0;
    };

    const handleSubmit = async (e) => {
        e.preventDefault();
        if (!validate()) return;

        setLoading(true);
        try {
            await User.register(formData.firstname.trim(), formData.lastname.trim(), formData.username.trim(),
                formData.email.trim(), formData.password);
        } catch (error) {
            toast({
                variant: "destructive",
                title: t("register.failedTitle"),
                description: error.response?.data?.message || t("register.failedBody")
            });
            setLoading(false);
            return;
        }
        // The answer is the same for new and known emails (no account enumeration), and a new account
        // must confirm its email before it can sign in (IMP-04), so send everyone to the login page.
        toast({
            title: t("register.checkEmailTitle"),
            description: t("register.checkEmailBody")
        });
        setLoading(false);
        navigate('/login?registered=1');
    };

    const handleGoogleLogin = () => {
        window.location.href = GOOGLE_LOGIN_URL;
    };

    return (
        <div className="flex min-h-screen items-center justify-center px-4 py-12">
            <Card className="relative w-full max-w-md text-foreground">
                <CardHeader className="text-center">
                    <div
                        className="mx-auto mb-2 flex h-10 w-10 items-center justify-center rounded-lg bg-primary">
                        <Film className="h-5 w-5 text-primary-foreground"/>
                    </div>
                    <CardTitle as="h1" className="text-2xl">{t("register.title")}</CardTitle>
                    <CardDescription className="text-muted-foreground">
                        {t("register.subtitle")}
                    </CardDescription>
                </CardHeader>
                <CardContent>
                    <form onSubmit={handleSubmit} noValidate className="space-y-4">
                        <div className="grid grid-cols-2 gap-4">
                            <div className="space-y-2">
                                <Label htmlFor="firstname" className={errors.firstname ? "text-destructive" : ""}>{t("fields.firstName")}</Label>
                                <Input id="firstname" placeholder={t("register.placeholders.firstName")} value={formData.firstname}
                                       onChange={handleChange} autoComplete="given-name"
                                       className={`bg-background text-foreground transition-colors ${errors.firstname ? 'border-destructive focus-visible:ring-destructive' : 'border-border'}`}/>
                                {errors.firstname && (
                                    <p className="flex items-center text-sm font-medium text-destructive mt-1">
                                        <AlertCircle className="mr-2 h-4 w-4 shrink-0"/>
                                        {errors.firstname}
                                    </p>
                                )}
                            </div>
                            <div className="space-y-2">
                                <Label htmlFor="lastname" className={errors.lastname ? "text-destructive" : ""}>{t("fields.lastName")}</Label>
                                <Input id="lastname" placeholder={t("register.placeholders.lastName")} value={formData.lastname}
                                       onChange={handleChange} autoComplete="family-name"
                                       className={`bg-background text-foreground transition-colors ${errors.lastname ? 'border-destructive focus-visible:ring-destructive' : 'border-border'}`}/>
                                {errors.lastname && (
                                    <p className="flex items-center text-sm font-medium text-destructive mt-1">
                                        <AlertCircle className="mr-2 h-4 w-4 shrink-0"/>
                                        {errors.lastname}
                                    </p>
                                )}
                            </div>
                        </div>
                        <div className="space-y-2">
                            <Label htmlFor="username"
                                   className={errors.username ? "text-destructive" : ""}>{t("fields.username")}</Label>
                            <Input id="username" placeholder={t("register.placeholders.username")} value={formData.username}
                                   onChange={handleChange} autoComplete="username"
                                   className={`bg-background text-foreground transition-colors ${errors.username ? 'border-destructive focus-visible:ring-destructive' : 'border-border'}`}/>
                            {errors.username ? (
                                <p className="flex items-center text-sm font-medium text-destructive mt-1">
                                    <AlertCircle className="mr-2 h-4 w-4 shrink-0"/>
                                    {errors.username}
                                </p>
                            ) : (
                                <p className="text-xs text-muted-foreground">{t("register.usernameHint")}</p>
                            )}
                        </div>
                        <div className="space-y-2">
                            <Label htmlFor="email" className={errors.email ? "text-destructive" : ""}>{t("fields.email")}</Label>
                            <Input id="email" type="email" placeholder={t("fields.emailPlaceholder")} value={formData.email}
                                   onChange={handleChange} autoComplete="email"
                                   className={`bg-background text-foreground transition-colors ${errors.email ? 'border-destructive focus-visible:ring-destructive' : 'border-border'}`}/>
                            {errors.email && (
                                <p className="flex items-center text-sm font-medium text-destructive mt-1">
                                    <AlertCircle className="mr-2 h-4 w-4 shrink-0"/>
                                    {errors.email}
                                </p>
                            )}
                        </div>
                        <div className="space-y-2">
                            <Label htmlFor="password"
                                   className={errors.password ? "text-destructive" : ""}>{t("fields.password")}</Label>
                            <Input id="password" type="password" value={formData.password}
                                   onChange={handleChange} autoComplete="new-password"
                                   className={`bg-background text-foreground transition-colors ${errors.password ? 'border-destructive focus-visible:ring-destructive' : 'border-border'}`}/>
                            {errors.password && (
                                <p className="flex items-center text-sm font-medium text-destructive mt-1">
                                    <AlertCircle className="mr-2 h-4 w-4 shrink-0"/>
                                    {errors.password}
                                </p>
                            )}
                        </div>
                        <Button type="submit"
                                className="w-full bg-primary text-primary-foreground shadow-ticket hover:opacity-90"
                                disabled={loading}>
                            {loading ? t("register.submitting") : t("register.submit")}
                        </Button>
                        <LegalTrans i18nKey="consent.signUp" className="text-center text-xs text-muted-foreground"/>
                    </form>

                    <div className="relative my-6">
                        <div className="absolute inset-0 flex items-center"><span
                            className="w-full border-t border-border"/></div>
                        <div className="relative flex justify-center text-xs uppercase"><span
                            className="bg-panel px-2 text-muted-foreground">{t("login.orContinue")}</span></div>
                    </div>

                    <Button type="button" variant="outline"
                            className="w-full border-border text-foreground hover:bg-secondary"
                            onClick={handleGoogleLogin}>
                        <svg className="mr-2 h-5 w-5" viewBox="0 0 24 24">
                            <path fill="#4285F4"
                                  d="M22.56 12.25c0-.78-.07-1.53-.2-2.25H12v4.26h5.92a5.06 5.06 0 01-2.2 3.32v2.77h3.57c2.08-1.92 3.28-4.74 3.28-8.1z"/>
                            <path fill="#34A853"
                                  d="M12 23c2.97 0 5.46-.98 7.28-2.66l-3.57-2.77c-.98.66-2.23 1.06-3.71 1.06-2.86 0-5.29-1.93-6.16-4.53H2.18v2.84C3.99 20.53 7.7 23 12 23z"/>
                            <path fill="#FBBC05"
                                  d="M5.84 14.09c-.22-.66-.35-1.36-.35-2.09s.13-1.43.35-2.09V7.07H2.18C1.43 8.55 1 10.22 1 12s.43 3.45 1.18 4.93l2.85-2.22.81-.62z"/>
                            <path fill="#EA4335"
                                  d="M12 5.38c1.62 0 3.06.56 4.21 1.64l3.15-3.15C17.45 2.09 14.97 1 12 1 7.7 1 3.99 3.47 2.18 7.07l3.66 2.84c.87-2.6 3.3-4.53 6.16-4.53z"/>
                        </svg>
                        {t("login.google")}
                    </Button>
                </CardContent>
                <CardFooter className="flex justify-center">
                    <p className="text-sm text-muted-foreground">
                        {t("register.haveAccount")}{' '}
                        <Link to="/login" className="text-primary underline underline-offset-4 hover:text-primary/80">{t("login.submit")}</Link>
                    </p>
                </CardFooter>
            </Card>
        </div>
    );
};

export default Register;
